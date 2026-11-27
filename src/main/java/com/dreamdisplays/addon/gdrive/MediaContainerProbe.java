package com.dreamdisplays.addon.gdrive;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Duration;

/**
 * Ultra-fast container inspector that probes remote video files via HTTP Range requests.
 * Parses ISO-BMFF (MP4, M4V, MOV) and Matroska/WebM headers to extract exact video duration,
 * width, and height without downloading the entire media file.
 */
public final class MediaContainerProbe {

    private static final int INITIAL_PROBE_BYTES = 131072;  // 128 KB
    private static final int TAIL_PROBE_BYTES = 4194304;     // 4 MB for large 8-10 GB video files

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.ALWAYS)
            .connectTimeout(Duration.ofSeconds(6))
            .build();

    public record ContainerInfo(
            long durationMs,
            int width,
            int height,
            boolean isSeekable,
            String format,
            byte[] headBytes,
            boolean hasAudio,
            byte[] tailBytes,
            long tailOffset
    ) {
        public ContainerInfo(long durationMs, int width, int height, boolean isSeekable, String format) {
            this(durationMs, width, height, isSeekable, format, new byte[0], true, new byte[0], 0L);
        }

        public ContainerInfo(long durationMs, int width, int height, boolean isSeekable, String format, byte[] headBytes) {
            this(durationMs, width, height, isSeekable, format, headBytes, true, new byte[0], 0L);
        }

        public ContainerInfo(long durationMs, int width, int height, boolean isSeekable, String format, byte[] headBytes, boolean hasAudio) {
            this(durationMs, width, height, isSeekable, format, headBytes, hasAudio, new byte[0], 0L);
        }
    }

    private MediaContainerProbe() {}

    /**
     * Probes the given direct media URL to retrieve container metadata.
     */
    public static ContainerInfo probe(String url) {
        if (url == null || url.isBlank()) {
            return fallbackInfo();
        }

        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                    .header("Range", "bytes=0-" + (INITIAL_PROBE_BYTES - 1))
                    .GET()
                    .build();

            HttpResponse<byte[]> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofByteArray());
            int statusCode = response.statusCode();
            if (statusCode != 200 && statusCode != 206) {
                return fallbackInfo();
            }

            boolean acceptsRanges = statusCode == 206 ||
                    response.headers().firstValue("accept-ranges").map(v -> v.contains("bytes")).orElse(false);

            byte[] headBytes = response.body();
            if (headBytes == null || headBytes.length < 16) {
                return fallbackInfo();
            }

            long totalContentLength = parseTotalContentLength(response);

            // 1. Try ISO-BMFF (MP4 / MOV / M4V)
            ContainerInfo mp4Info = parseIsoBmff(headBytes, url, totalContentLength, acceptsRanges);
            if (mp4Info != null && mp4Info.durationMs() > 0) {
                return mp4Info;
            }

            // 2. Try Matroska / WebM
            ContainerInfo mkvInfo = parseMatroska(headBytes, acceptsRanges);
            if (mkvInfo != null && mkvInfo.durationMs() > 0) {
                return mkvInfo;
            }

            // 3. Try AVI (RIFF)
            ContainerInfo aviInfo = parseAvi(headBytes, acceptsRanges);
            if (aviInfo != null && aviInfo.durationMs() > 0) {
                return aviInfo;
            }

            // If we got partial dimensions or duration, combine them
            if (mp4Info != null) {
                return mp4Info;
            }
            if (mkvInfo != null) {
                return mkvInfo;
            }
            if (aviInfo != null) {
                return aviInfo;
            }

            return new ContainerInfo(0L, 1920, 1080, acceptsRanges, "auto", headBytes);
        } catch (Exception ignored) {}

        return fallbackInfo();
    }

    private static ContainerInfo parseAvi(byte[] bytes, boolean acceptsRanges) {
        if (bytes == null || bytes.length < 56) return null;
        if (bytes[0] != 'R' || bytes[1] != 'I' || bytes[2] != 'F' || bytes[3] != 'F') return null;
        if (bytes[8] != 'A' || bytes[9] != 'V' || bytes[10] != 'I' || bytes[11] != ' ') return null;

        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 12; i + 48 < bytes.length; i++) {
            if (bytes[i] == 'a' && bytes[i + 1] == 'v' && bytes[i + 2] == 'i' && bytes[i + 3] == 'h') {
                buf.position(i + 8);
                long microSecPerFrame = Integer.toUnsignedLong(buf.getInt());
                buf.getInt(); // maxBytesPerSec
                buf.getInt(); // padding
                buf.getInt(); // flags
                long totalFrames = Integer.toUnsignedLong(buf.getInt());
                buf.getInt(); // initialFrames
                buf.getInt(); // streams
                buf.getInt(); // suggestedBufferSize
                int width = buf.getInt();
                int height = buf.getInt();

                long durationMs = (totalFrames * microSecPerFrame) / 1000L;
                if (durationMs > 0 || width > 0) {
                    return new ContainerInfo(
                            durationMs,
                            width > 0 ? width : 1920,
                            height > 0 ? height : 1080,
                            acceptsRanges,
                            "avi",
                            bytes
                    );
                }
            }
        }
        return null;
    }

    private static ContainerInfo parseIsoBmff(byte[] bytes, String url, long totalLength, boolean acceptsRanges) {
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN);
        long durationMs = 0;
        int width = 0;
        int height = 0;
        boolean hasAudio = false;

        int limit = bytes.length;
        int cursor = 0;

        boolean foundMoov = false;

        while (cursor + 8 <= limit) {
            buf.position(cursor);
            long size = Integer.toUnsignedLong(buf.getInt());
            byte[] typeBytes = new byte[4];
            buf.get(typeBytes);
            String type = new String(typeBytes, java.nio.charset.StandardCharsets.US_ASCII);

            if (size == 1) { // 64-bit extended size
                if (cursor + 16 > limit) break;
                size = buf.getLong();
            } else if (size == 0) { // Extends to end of file
                size = limit - cursor;
            }

            if (size < 8) break;

            if ("moov".equals(type)) {
                foundMoov = true;
                int moovEnd = (int) Math.min(cursor + size, limit);
                int innerCursor = cursor + 8;

                while (innerCursor + 8 <= moovEnd) {
                    buf.position(innerCursor);
                    long innerSize = Integer.toUnsignedLong(buf.getInt());
                    byte[] innerTypeBytes = new byte[4];
                    buf.get(innerTypeBytes);
                    String innerType = new String(innerTypeBytes, java.nio.charset.StandardCharsets.US_ASCII);

                    if (innerSize < 8) break;

                    if ("mvhd".equals(innerType)) {
                        int mvhdPayload = innerCursor + 8;
                        if (mvhdPayload < moovEnd) {
                            buf.position(mvhdPayload);
                            int version = buf.get() & 0xFF;
                            buf.get(); buf.get(); buf.get(); // Flags

                            long timescale;
                            long duration;
                            if (version == 1) {
                                buf.getLong(); // Creation
                                buf.getLong(); // Modification
                                timescale = Integer.toUnsignedLong(buf.getInt());
                                duration = buf.getLong();
                            } else {
                                buf.getInt(); // Creation
                                buf.getInt(); // Modification
                                timescale = Integer.toUnsignedLong(buf.getInt());
                                duration = Integer.toUnsignedLong(buf.getInt());
                            }

                            if (timescale > 0 && duration > 0 && duration != 0xFFFFFFFFL) {
                                durationMs = (long) ((duration / (double) timescale) * 1000.0);
                            }

                            // next_track_ID is the last 4 bytes of mvhd payload (offset 96 for v0, 108 for v1)
                            int nextTrackOffset = (version == 1) ? (mvhdPayload + 108) : (mvhdPayload + 96);
                            if (nextTrackOffset + 4 <= moovEnd && nextTrackOffset + 4 <= limit) {
                                buf.position(nextTrackOffset);
                                long nextTrackId = Integer.toUnsignedLong(buf.getInt());
                                if (nextTrackId > 2) {
                                    hasAudio = true;
                                }
                            }
                        }
                    } else if ("trak".equals(innerType)) {
                        // Inspect trak for tkhd (dimensions)
                        int trakEnd = (int) Math.min(innerCursor + innerSize, moovEnd);
                        int trakCursor = innerCursor + 8;
                        while (trakCursor + 8 <= trakEnd) {
                            buf.position(trakCursor);
                            long trakSubSize = Integer.toUnsignedLong(buf.getInt());
                            byte[] trakSubType = new byte[4];
                            buf.get(trakSubType);
                            String subName = new String(trakSubType, java.nio.charset.StandardCharsets.US_ASCII);

                            if ("tkhd".equals(subName) && trakSubSize >= 84) {
                                int tkhdPayload = trakCursor + 8;
                                buf.position(tkhdPayload);
                                int tkhdVer = buf.get() & 0xFF;
                                buf.get(); buf.get(); buf.get(); // Flags

                                // Width and height in tkhd payload (16.16 fixed point)
                                int dimOffset = (tkhdVer == 1) ? (tkhdPayload + 88) : (tkhdPayload + 76);
                                if (dimOffset + 8 > trakCursor + (int) trakSubSize) {
                                    dimOffset = trakCursor + (int) trakSubSize - 8;
                                }
                                if (dimOffset + 8 <= trakEnd && dimOffset + 8 <= limit) {
                                    buf.position(dimOffset);
                                    int trackW = buf.getInt() >> 16;
                                    int trackH = buf.getInt() >> 16;
                                    if (trackW > 0 && trackH > 0 && trackW > width) {
                                        width = trackW;
                                        height = trackH;
                                    }
                                }
                            } else if ("mdia".equals(subName)) {
                                int mdiaEnd = (int) Math.min(trakCursor + trakSubSize, trakEnd);
                                int mdiaCursor = trakCursor + 8;
                                while (mdiaCursor + 8 <= mdiaEnd) {
                                    buf.position(mdiaCursor);
                                    long mdiaSubSize = Integer.toUnsignedLong(buf.getInt());
                                    byte[] mdiaSubType = new byte[4];
                                    buf.get(mdiaSubType);
                                    String mdiaSubName = new String(mdiaSubType, java.nio.charset.StandardCharsets.US_ASCII);
                                    if ("hdlr".equals(mdiaSubName) && mdiaSubSize >= 16) {
                                        buf.position(mdiaCursor + 16);
                                        byte[] handlerType = new byte[4];
                                        buf.get(handlerType);
                                        String hType = new String(handlerType, java.nio.charset.StandardCharsets.US_ASCII);
                                        if ("soun".equalsIgnoreCase(hType)) {
                                            hasAudio = true;
                                        }
                                    } else if ("minf".equals(mdiaSubName)) {
                                        int minfEnd = (int) Math.min(mdiaCursor + mdiaSubSize, mdiaEnd);
                                        int minfCursor = mdiaCursor + 8;
                                        while (minfCursor + 8 <= minfEnd) {
                                            buf.position(minfCursor);
                                            long minfSubSize = Integer.toUnsignedLong(buf.getInt());
                                            byte[] minfSubType = new byte[4];
                                            buf.get(minfSubType);
                                            String minfSubName = new String(minfSubType, java.nio.charset.StandardCharsets.US_ASCII);
                                            if ("smhd".equals(minfSubName)) {
                                                hasAudio = true;
                                            }
                                            if (minfSubSize < 8) break;
                                            minfCursor += (int) minfSubSize;
                                        }
                                    }
                                    if (mdiaSubSize < 8) break;
                                    mdiaCursor += (int) mdiaSubSize;
                                }
                            }
                            if (trakSubSize < 8) break;
                            trakCursor += (int) trakSubSize;
                        }
                    }

                    innerCursor += (int) innerSize;
                }
                break;
            }

            if ("mdat".equals(type) && size > 8) {
                long mdatEnd = cursor + size;
                if (acceptsRanges && totalLength > mdatEnd && url != null) {
                    long moovStart = mdatEnd;
                    byte[] moovData = fetchRange(url, moovStart, totalLength - 1);
                    if (moovData != null && moovData.length >= 16) {
                        ContainerInfo tailInfo = parseTailMoov(moovData, moovStart, acceptsRanges, bytes);
                        if (tailInfo != null && tailInfo.durationMs() > 0) {
                            return tailInfo;
                        }
                    }
                }
            }

            if (size > limit - cursor) {
                break;
            }

            cursor += (int) size;
        }

        // If moov was not found near the head, check the tail if file is seekable
        if (!foundMoov && acceptsRanges && totalLength > INITIAL_PROBE_BYTES && url != null) {
            long tailProbeBytes = Math.min(totalLength, 16L * 1024L * 1024L); // 16 MB tail probe
            long tailStart = Math.max(0, totalLength - tailProbeBytes);
            byte[] tailBytes = fetchRange(url, tailStart, totalLength - 1);
            if (tailBytes != null) {
                ContainerInfo tailInfo = parseTailMoov(tailBytes, tailStart, acceptsRanges, bytes);
                if (tailInfo != null && tailInfo.durationMs() > 0) {
                    return tailInfo;
                }
            }
        }

        if (durationMs > 0 || width > 0) {
            int safeW = width > 0 ? ((width + 1) & ~1) : 1920;
            int safeH = height > 0 ? ((height + 1) & ~1) : 1080;
            return new ContainerInfo(
                    durationMs,
                    safeW,
                    safeH,
                    acceptsRanges,
                    "mp4",
                    bytes,
                    hasAudio
            );
        }

        return null;
    }

    private static ContainerInfo parseTailMoov(byte[] bytes, boolean acceptsRanges) {
        return parseTailMoov(bytes, 0L, acceptsRanges, new byte[0]);
    }

    private static ContainerInfo parseTailMoov(byte[] bytes, long tailOffset, boolean acceptsRanges, byte[] headBytes) {
        if (bytes == null || bytes.length < 16) return null;
        for (int i = 0; i + 8 <= bytes.length; i++) {
            if (bytes[i] == 'm' && bytes[i + 1] == 'o' && bytes[i + 2] == 'o' && bytes[i + 3] == 'v') {
                int moovStart = Math.max(0, i - 4);
                byte[] slice = new byte[bytes.length - moovStart];
                System.arraycopy(bytes, moovStart, slice, 0, slice.length);
                ContainerInfo info = parseIsoBmff(slice, null, 0, false);
                if (info != null && (info.durationMs() > 0 || info.width() > 0)) {
                    long exactTailOffset = tailOffset + moovStart;
                    return new ContainerInfo(
                            info.durationMs(),
                            info.width(),
                            info.height(),
                            acceptsRanges,
                            "mp4",
                            headBytes != null ? headBytes : new byte[0],
                            info.hasAudio(),
                            slice,
                            exactTailOffset
                    );
                }
            }
        }
        return null;
    }

    private static ContainerInfo parseMatroska(byte[] bytes, boolean acceptsRanges) {
        if (bytes.length < 4) return null;
        if ((bytes[0] & 0xFF) != 0x1A || (bytes[1] & 0xFF) != 0x45
                || (bytes[2] & 0xFF) != 0xDF || (bytes[3] & 0xFF) != 0xA3) {
            return null; // Not EBML
        }

        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            long durationMs = 0;
            int width = 0;
            int height = 0;
            boolean hasAudio = false;

            // Simplified scan for Duration and Dimensions in the header chunk
            for (int i = 0; i < bytes.length - 12; i++) {
                // TimecodeScale: 0x2A 0xD7 0xB1
                // Duration: 0x44 0x89
                if ((bytes[i] & 0xFF) == 0x44 && (bytes[i + 1] & 0xFF) == 0x89) {
                    int len = bytes[i + 2] & 0xFF;
                    if (len == 4 && i + 7 < bytes.length) {
                        ByteBuffer fb = ByteBuffer.wrap(bytes, i + 3, 4);
                        float durSec = fb.getFloat();
                        if (durSec > 0 && durSec < 864000) {
                            durationMs = (long) (durSec * 1000.0);
                        }
                    } else if (len == 8 && i + 11 < bytes.length) {
                        ByteBuffer db = ByteBuffer.wrap(bytes, i + 3, 8);
                        double durSec = db.getDouble();
                        if (durSec > 0 && durSec < 864000) {
                            durationMs = (long) (durSec * 1000.0);
                        }
                    }
                }

                // PixelWidth: 0xB0
                if ((bytes[i] & 0xFF) == 0xB0 && i + 3 < bytes.length) {
                    int len = bytes[i + 1] & 0x7F;
                    if (len == 1) width = bytes[i + 2] & 0xFF;
                    else if (len == 2) width = ((bytes[i + 2] & 0xFF) << 8) | (bytes[i + 3] & 0xFF);
                }

                // PixelHeight: 0xBA
                if ((bytes[i] & 0xFF) == 0xBA && i + 3 < bytes.length) {
                    int len = bytes[i + 1] & 0x7F;
                    if (len == 1) height = bytes[i + 2] & 0xFF;
                    else if (len == 2) height = ((bytes[i + 2] & 0xFF) << 8) | (bytes[i + 3] & 0xFF);
                }

                // TrackType: 0x83 (1 = video, 2 = audio)
                if ((bytes[i] & 0xFF) == 0x83 && i + 2 < bytes.length) {
                    int type = bytes[i + 2] & 0xFF;
                    if (type == 2) {
                        hasAudio = true;
                    }
                }
            }

            if (durationMs > 0 || width > 0) {
                int safeW = width > 0 ? ((width + 1) & ~1) : 1920;
                int safeH = height > 0 ? ((height + 1) & ~1) : 1080;
                return new ContainerInfo(
                        durationMs,
                        safeW,
                        safeH,
                        acceptsRanges,
                        "webm",
                        bytes,
                        hasAudio
                );
            }
        } catch (Exception ignored) {}

        return null;
    }

    public static byte[] fetchRange(String url, long from, long to) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                    .header("Range", "bytes=" + from + "-" + to)
                    .GET()
                    .build();

            HttpResponse<byte[]> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() == 200 || response.statusCode() == 206) {
                return response.body();
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static long parseTotalContentLength(HttpResponse<?> response) {
        String contentRange = response.headers().firstValue("content-range").orElse(null);
        if (contentRange != null && contentRange.contains("/")) {
            String totalStr = contentRange.substring(contentRange.lastIndexOf('/') + 1).trim();
            try {
                return Long.parseLong(totalStr);
            } catch (NumberFormatException ignored) {}
        }
        return response.headers().firstValueAsLong("content-length").orElse(-1L);
    }

    private static ContainerInfo fallbackInfo() {
        return new ContainerInfo(0L, 1920, 1080, true, "mp4");
    }
}
