package com.dreamdisplays.addon.gdrive;

import com.dreamdisplays.api.media.source.MediaMetadata;
import com.dreamdisplays.api.media.source.ResolvedMedia;
import com.dreamdisplays.api.media.stream.MediaStream;
import com.dreamdisplays.api.media.stream.MediaStreamType;
import com.dreamdisplays.api.media.stream.SubtitleTrack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Handles communication with Google Drive servers and Google Workspace Video APIs.
 * Supports progressive transcode extraction, virus-scan warning bypass, container probing,
 * and high-priority resolution for flawless playback inside Minecraft.
 */
public final class GoogleDriveApiClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(GoogleDriveApiClient.class);

    private static final CookieManager COOKIE_MANAGER = new CookieManager(null, CookiePolicy.ACCEPT_ALL);

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.ALWAYS)
            .cookieHandler(COOKIE_MANAGER)
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private static final Pattern FORM_ACTION_PATTERN = Pattern.compile(
            "<form[^>]*id=[\"']download-form[\"'][^>]*action=[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern LINK_HREF_PATTERN = Pattern.compile(
            "<a[^>]*id=[\"']uc-download-link[\"'][^>]*href=[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern INPUT_TAG_PATTERN = Pattern.compile(
            "<input[^>]+name=[\"']([^\"']+)[\"'][^>]+value=[\"']([^\"']*)[\"']|<input[^>]+value=[\"']([^\"']*)[\"'][^>]+name=[\"']([^\"']+)[\"']",
            Pattern.CASE_INSENSITIVE
    );

    private static final Pattern CONFIRM_PARAM_PATTERN = Pattern.compile(
            "[?&]confirm=([a-zA-Z0-9_-]+)"
    );

    private static final Pattern UUID_PARAM_PATTERN = Pattern.compile(
            "[?&]uuid=([a-zA-Z0-9_-]+)"
    );

    private static final Pattern DURATION_MILLIS_PATTERN = Pattern.compile(
            "[\"'](?:durationMillis|duration)[\"']\\s*:\\s*[\"']?([0-9]+)[\"']?"
    );

    private static final Pattern TITLE_TAG_PATTERN = Pattern.compile(
            "<title>([^<]+)</title>",
            Pattern.CASE_INSENSITIVE
    );

    private static final long KEY_CACHE_TTL_MS = 6L * 60L * 60L * 1000L; // 6 hours
    private static volatile String cachedPlaybackApiKey;
    private static volatile long cachedKeyTimestampMs;

    private GoogleDriveApiClient() {}

    /**
     * Obtains the runtime public playback key from Google Drive's /preview or /view HTML
     * (or an optional user override via -Ddreamdisplays.gdrive.apiKey / GDRIVE_PLAYBACK_API_KEY).
     */
    static String resolvePlaybackApiKey(String fileId, boolean forceRefresh) {
        String configured = System.getProperty("dreamdisplays.gdrive.apiKey");
        if (configured == null || configured.isBlank()) {
            configured = System.getenv("GDRIVE_PLAYBACK_API_KEY");
        }
        if (configured != null && !configured.isBlank()) {
            return configured.trim();
        }

        if (!forceRefresh && cachedPlaybackApiKey != null
                && (System.currentTimeMillis() - cachedKeyTimestampMs) < KEY_CACHE_TTL_MS) {
            return cachedPlaybackApiKey;
        }

        String[] probeUrls = {
                GoogleDriveUrlHelper.toPreviewUrl(fileId),
                GoogleDriveUrlHelper.toCanonicalViewUrl(fileId)
        };
        for (String pageUrl : probeUrls) {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(pageUrl))
                        .timeout(Duration.ofSeconds(8))
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                        .GET()
                        .build();
                HttpResponse<String> resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() == 200 && resp.body() != null) {
                    String key = GoogleDriveUrlHelper.extractPlaybackApiKey(resp.body());
                    if (key != null && !key.isBlank()) {
                        cachedPlaybackApiKey = key;
                        cachedKeyTimestampMs = System.currentTimeMillis();
                        return key;
                    }
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    /**
     * Resolves a Google Drive file ID into fully structured ResolvedMedia.
     * Tries Tier 1 (Google Workspace Video Playback API) first for instant multi-quality ladders.
     * If un-transcoded or private, falls back to Tier 2 (Direct download + virus confirmation bypass + container probe).
     * If needed, falls back to Tier 3 (yt-dlp canonical extraction).
     */
    public static ResolvedMedia resolve(String fileId, String originalUrl) {
        if (fileId == null || fileId.isBlank()) {
            throw new IllegalArgumentException("Invalid Google Drive file ID.");
        }

        LOGGER.info("[GDrive Addon] Resolving Google Drive video: fileId={}, originalUrl={}", fileId, originalUrl);

        // Tier 1: Try in-process Google Workspace Video Playback API
        try {
            ResolvedMedia apiResolved = resolveViaPlaybackApi(fileId);
            if (apiResolved != null && !apiResolved.getStreams().isEmpty()) {
                LOGGER.info("[GDrive Addon] Successfully resolved via Google Workspace Video API: {} streams found, duration={}ms",
                        apiResolved.getStreams().size(),
                        apiResolved.getMetadata().getDurationMs());
                return apiResolved;
            }
        } catch (Exception e) {
            LOGGER.debug("[GDrive Addon] Tier 1 Playback API did not succeed for {}: {}", fileId, e.getMessage());
        }

        // Tier 2: Try direct download endpoint with virus confirmation bypass & ranged container probe
        try {
            ResolvedMedia directResolved = resolveViaDirectDownload(fileId);
            if (directResolved != null && !directResolved.getStreams().isEmpty()) {
                LOGGER.info("[GDrive Addon] Successfully resolved via Direct Download with confirmation bypass: duration={}ms",
                        directResolved.getMetadata().getDurationMs());
                return directResolved;
            }
        } catch (Exception e) {
            LOGGER.debug("[GDrive Addon] Tier 2 Direct Download did not succeed for {}: {}", fileId, e.getMessage());
        }

        // Tier 3: yt-dlp fallback with canonical Google Drive URL
        try {
            ResolvedMedia ytdlpResolved = resolveViaYtDlp(fileId);
            if (ytdlpResolved != null && !ytdlpResolved.getStreams().isEmpty()) {
                LOGGER.info("[GDrive Addon] Successfully resolved via yt-dlp fallback for {}", fileId);
                return ytdlpResolved;
            }
        } catch (Exception e) {
            LOGGER.warn("[GDrive Addon] Tier 3 yt-dlp fallback failed for {}: {}", fileId, e.getMessage());
        }

        throw new IllegalStateException("Unable to resolve Google Drive video: " + fileId + ". Ensure the file is shared with 'Anyone with the link'.");
    }

    /**
     * Tier 1: Google Workspace Video Playback API.
     * Returns all progressive transcode qualities (1080p, 720p, 480p, 360p), metadata, duration, thumbnails.
     */
    private static ResolvedMedia resolveViaPlaybackApi(String fileId) throws Exception {
        for (int attempt = 0; attempt < 2; attempt++) {
            String apiKey = resolvePlaybackApiKey(fileId, attempt > 0);
            if (apiKey == null || apiKey.isBlank()) {
                return null;
            }
            String apiUrl = GoogleDriveUrlHelper.toApiPlaybackUrl(fileId, apiKey);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .timeout(Duration.ofSeconds(8))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                    .header("Referer", "https://drive.google.com/")
                    .GET()
                    .build();

            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
            if ((response.statusCode() == 400 || response.statusCode() == 403) && attempt == 0) {
                cachedPlaybackApiKey = null;
                continue;
            }
            if (response.statusCode() != 200) {
                return null;
            }

            String json = response.body();
            if (json == null || json.isBlank() || !json.contains("mediaStreamingData")) {
                return null;
            }

            return parsePlaybackApiResponse(json, fileId);
        }
        return null;
    }

    private static ResolvedMedia parsePlaybackApiResponse(String json, String fileId) {
        // Extract title
        String title = extractJsonString(json, "title");
        if (title == null || title.isBlank()) {
            title = "Google Drive Video (" + fileId + ")";
        }

        // Extract duration in seconds (e.g. "124.5s")
        long durationMs = 0L;
        String durationStr = extractJsonString(json, "duration");
        if (durationStr != null) {
            try {
                String clean = durationStr.replace("s", "").trim();
                double sec = Double.parseDouble(clean);
                durationMs = (long) (sec * 1000.0);
            } catch (Exception ignored) {}
        }

        // Extract thumbnail
        String thumbnailUrl = null;
        int thumbIdx = json.indexOf("\"thumbnails\"");
        if (thumbIdx >= 0) {
            int urlIdx = json.indexOf("\"url\":", thumbIdx);
            if (urlIdx >= 0) {
                thumbnailUrl = extractJsonStringAt(json, urlIdx + 6);
            }
        }

        // Extract progressive transcodes
        List<MediaStream> streamList = new ArrayList<>();
        String fallbackUrl = GoogleDriveUrlHelper.toDirectDownloadUrl(fileId);
        extractProgressiveStreams(json, streamList, fileId, fallbackUrl);

        if (streamList.isEmpty()) {
            return null;
        }

        // Sort qualities from highest to lowest
        streamList.sort((a, b) -> Integer.compare(
                b.getHeight() != null ? b.getHeight() : 0,
                a.getHeight() != null ? a.getHeight() : 0
        ));

        MediaMetadata metadata = new MediaMetadata(
                title,
                "Google Drive",
                durationMs > 0 ? durationMs : null,
                thumbnailUrl,
                null,
                null,
                null
        );

        return new ResolvedMedia(
                streamList,
                metadata,
                false, // not live
                true,  // isSeekable
                Collections.emptyList()
        );
    }

    @SuppressWarnings("unchecked")
    public static void markUrlSilent(String url) {
        if (url == null || url.isBlank()) return;
        try {
            Class<?> psmClass = Class.forName("com.dreamdisplays.media.player.managers.PlaybackSessionManager");
            try {
                java.lang.reflect.Method m = psmClass.getDeclaredMethod("access$getSILENT_SOURCES$cp");
                m.setAccessible(true);
                java.util.Set<String> set = (java.util.Set<String>) m.invoke(null);
                if (set != null) {
                    set.add(url);
                    LOGGER.info("[GDrive Addon] Marked silent source in PlaybackSessionManager: {}", url);
                    return;
                }
            } catch (Throwable ignored) {}

            for (java.lang.reflect.Field f : psmClass.getDeclaredFields()) {
                if (f.getName().contains("SILENT_SOURCES")) {
                    f.setAccessible(true);
                    java.util.Set<String> set = (java.util.Set<String>) f.get(null);
                    if (set != null) {
                        set.add(url);
                        LOGGER.info("[GDrive Addon] Marked silent source in PlaybackSessionManager: {}", url);
                        return;
                    }
                }
            }
        } catch (Throwable t) {
            LOGGER.debug("[GDrive Addon] Note marking silent source: {}", t.getMessage());
        }
    }

    private static void extractProgressiveStreams(String json, List<MediaStream> out, String fileId, String fallbackUrl) {
        int progIdx = json.indexOf("\"progressiveTranscodes\"");
        int adaptIdx = json.indexOf("\"adaptiveTranscodes\"");

        if (progIdx >= 0) {
            int progEnd = adaptIdx > progIdx ? adaptIdx : json.length();
            parseTranscodeArray(json, progIdx, progEnd, out, fileId, fallbackUrl);
        }
        if (adaptIdx >= 0) {
            int adaptEnd = json.length();
            parseTranscodeArray(json, adaptIdx, adaptEnd, out, fileId, fallbackUrl);
        }

        boolean hasAudio = out.stream().anyMatch(s -> s.getType() == MediaStreamType.AUDIO || s.getType() == MediaStreamType.VIDEO_AUDIO);
        if (!hasAudio && !out.isEmpty()) {
            List<MediaStream> updated = new ArrayList<>();
            for (MediaStream s : out) {
                markUrlSilent(s.getUrl());
                updated.add(new MediaStream(
                        s.getUrl(),
                        MediaStreamType.VIDEO_AUDIO,
                        s.getCodec(),
                        s.getWidth(),
                        s.getHeight(),
                        s.getFps(),
                        s.getBitrate(),
                        s.getAudioTrackName(),
                        s.getAudioTrackLang(),
                        s.isDefault(),
                        s.getSeekByDecoding()
                ));
            }
            out.clear();
            out.addAll(updated);
        }
    }

    private static void parseTranscodeArray(String json, int startIdx, int endIdx, List<MediaStream> out, String fileId, String fallbackUrl) {
        int searchIdx = startIdx;
        while (searchIdx < endIdx) {
            int urlKeyIdx = json.indexOf("\"url\":", searchIdx);
            if (urlKeyIdx < 0 || urlKeyIdx >= endIdx) break;

            String streamUrl = extractJsonStringAt(json, urlKeyIdx + 6);
            if (streamUrl == null || streamUrl.isBlank()) {
                searchIdx = urlKeyIdx + 6;
                continue;
            }

            streamUrl = streamUrl.replace("\\u0026", "&");

            int nextObj = json.indexOf("}", urlKeyIdx);
            int blockEnd = json.indexOf("}", nextObj + 1);
            if (blockEnd < 0) blockEnd = urlKeyIdx + 500;

            String block = json.substring(urlKeyIdx, Math.min(json.length(), blockEnd + 100));

            int rawHeight = extractInt(block, "height", 0);
            int rawWidth = extractInt(block, "width", 0);
            double fps = extractDouble(block, "videoFps", 30.0);
            int bitrate = extractInt(block, "bitrate", 0);
            String vcodec = extractJsonString(block, "videoCodecString");
            String acodec = extractJsonString(block, "audioCodecString");

            boolean hasAudioCodec = acodec != null && !acodec.isBlank() && !"none".equalsIgnoreCase(acodec);
            boolean hasVideoCodec = vcodec != null && !vcodec.isBlank() && !"none".equalsIgnoreCase(vcodec);

            if (rawHeight > 0 || hasVideoCodec) {
                int height = rawHeight > 0 ? ((rawHeight + 1) & ~1) : 1080;
                int width = rawWidth > 0 ? ((rawWidth + 1) & ~1) : (height * 16 / 9);

                MediaStreamType streamType = hasAudioCodec ? MediaStreamType.VIDEO_AUDIO : MediaStreamType.VIDEO;

                String proxiedUrl = GoogleDriveStreamProxy.getInstance().registerStream(
                        fileId,
                        streamUrl,
                        fallbackUrl,
                        0,
                        "video/mp4",
                        null
                );

                if (!hasAudioCodec) {
                    markUrlSilent(proxiedUrl);
                }

                MediaStream stream = new MediaStream(
                        proxiedUrl,
                        streamType,
                        hasVideoCodec ? vcodec : "h264",
                        width,
                        height,
                        fps > 0 ? fps : 30.0,
                        bitrate > 0 ? bitrate : null,
                        null,
                        null,
                        !streamListContainsHeight(out, height),
                        false
                );
                out.add(stream);
            } else if (hasAudioCodec) {
                String proxiedAudioUrl = GoogleDriveStreamProxy.getInstance().registerStream(
                        fileId + "_audio",
                        streamUrl,
                        fallbackUrl,
                        0,
                        "audio/mp4",
                        null
                );

                MediaStream audioStream = new MediaStream(
                        proxiedAudioUrl,
                        MediaStreamType.AUDIO,
                        acodec,
                        null,
                        null,
                        null,
                        bitrate > 0 ? bitrate : null,
                        "Default",
                        "und",
                        true,
                        false
                );
                out.add(audioStream);
            }

            searchIdx = urlKeyIdx + streamUrl.length() + 6;
        }
    }

    private static boolean streamListContainsHeight(List<MediaStream> list, int height) {
        for (MediaStream s : list) {
            if (s.getHeight() != null && s.getHeight() == height) return true;
        }
        return false;
    }

    /**
     * Extracts the authorized direct download URL with dynamic uuid and confirmation token from Google's HTML page.
     */
    public static String extractBypassUrl(String html, String fileId) {
        if (html == null || html.isBlank()) return null;

        String actionUrl = null;
        Matcher formMatcher = FORM_ACTION_PATTERN.matcher(html);
        if (formMatcher.find()) {
            actionUrl = formMatcher.group(1).replace("&amp;", "&");
        } else {
            Matcher linkMatcher = LINK_HREF_PATTERN.matcher(html);
            if (linkMatcher.find()) {
                actionUrl = linkMatcher.group(1).replace("&amp;", "&");
            }
        }

        Map<String, String> inputs = new HashMap<>();
        Matcher inputMatcher = INPUT_TAG_PATTERN.matcher(html);
        while (inputMatcher.find()) {
            String name = inputMatcher.group(1) != null ? inputMatcher.group(1) : inputMatcher.group(4);
            String val = inputMatcher.group(2) != null ? inputMatcher.group(2) : inputMatcher.group(3);
            if (name != null && val != null) {
                inputs.put(name.toLowerCase(Locale.ROOT), val);
            }
        }

        String confirm = inputs.get("confirm");
        String uuid = inputs.get("uuid");
        String id = inputs.getOrDefault("id", fileId);

        if (confirm == null) {
            Matcher confirmMatcher = CONFIRM_PARAM_PATTERN.matcher(html);
            if (confirmMatcher.find()) confirm = confirmMatcher.group(1);
        }
        if (uuid == null) {
            Matcher uuidMatcher = UUID_PARAM_PATTERN.matcher(html);
            if (uuidMatcher.find()) uuid = uuidMatcher.group(1);
        }

        if (actionUrl == null || actionUrl.isBlank()) {
            actionUrl = "https://drive.usercontent.google.com/download";
        }
        if (!actionUrl.startsWith("http")) {
            actionUrl = "https://drive.usercontent.google.com" + (actionUrl.startsWith("/") ? "" : "/") + actionUrl;
        }

        int qIdx = actionUrl.indexOf('?');
        String base = qIdx >= 0 ? actionUrl.substring(0, qIdx) : actionUrl;

        StringBuilder sb = new StringBuilder(base);
        sb.append("?id=").append(id != null ? id : fileId);
        sb.append("&export=download");
        sb.append("&confirm=").append(confirm != null ? confirm : "t");
        if (uuid != null && !uuid.isBlank()) {
            sb.append("&uuid=").append(uuid);
        }
        return sb.toString();
    }

    /**
     * Resolves the fresh direct download URL with virus confirmation and dynamic uuid token.
     */
    public static String resolveDirectDownloadUrl(String fileId) {
        try {
            String initialUrl = GoogleDriveUrlHelper.toDirectDownloadUrl(fileId);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(initialUrl))
                    .timeout(Duration.ofSeconds(10))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                    .GET()
                    .build();

            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
            String contentType = response.headers().firstValue("content-type").orElse("");
            if (contentType.contains("text/html")) {
                String html = response.body();
                if (html != null && (html.contains("Quota exceeded") || html.contains("Too many users have viewed or downloaded this file recently"))) {
                    throw new IllegalStateException("Google Drive download quota exceeded for file " + fileId
                            + " (anonymous bandwidth limit). Fix: In Google Drive, right-click the file -> 'Make a copy', and play the link of the copy!");
                }
                String bypass = extractBypassUrl(html, fileId);
                if (bypass != null) {
                    return bypass;
                }
            }
            return response.uri().toString();
        } catch (Exception e) {
            LOGGER.debug("[GDrive Addon] Direct download URL resolution note: {}", e.getMessage());
            if (e instanceof IllegalStateException) {
                throw (IllegalStateException) e;
            }
            return GoogleDriveUrlHelper.toAuthorizedDownloadUrl(fileId, "t", null);
        }
    }

    /**
     * Tier 2: Direct Download with virus scan confirmation bypass.
     * Bypasses the HTML warning page Google serves for large files (>25MB/100MB),
     * queries container headers for exact dimensions & duration, and returns ResolvedMedia.
     */
    private static ResolvedMedia resolveViaDirectDownload(String fileId) throws Exception {
        String finalDirectUrl = resolveDirectDownloadUrl(fileId);
        String title = "Google Drive Video (" + fileId + ")";

        // Now probe the final direct URL for exact container metadata (duration, width, height)
        MediaContainerProbe.ContainerInfo containerInfo = MediaContainerProbe.probe(finalDirectUrl);

        int rawHeight = containerInfo.height() > 0 ? containerInfo.height() : 1080;
        int rawWidth = containerInfo.width() > 0 ? containerInfo.width() : 1920;
        // Ensure dimensions are strictly even (e.g. 1543x1080 -> 1544x1080) for NV12 chroma subsampling & HW decoders
        int height = (rawHeight + 1) & ~1;
        int width = (rawWidth + 1) & ~1;
        long durationMs = containerInfo.durationMs();

        if (durationMs <= 0) {
            long pageDur = extractDurationFromViewPage(fileId);
            if (pageDur > 0) {
                durationMs = pageDur;
            }
        }

        String proxiedUrl = GoogleDriveStreamProxy.getInstance().registerStream(
                fileId,
                finalDirectUrl,
                finalDirectUrl,
                0,
                "video/mp4",
                containerInfo.headBytes(),
                containerInfo.tailBytes(),
                containerInfo.tailOffset()
        );

        if (!containerInfo.hasAudio()) {
            markUrlSilent(proxiedUrl);
        }

        // Build stream ladder: Native resolution, plus standard downscaled options preserving the exact aspect ratio
        List<MediaStream> streams = new ArrayList<>();
        boolean nativeIsDefault = height <= 1080;
        streams.add(new MediaStream(
                proxiedUrl + "&quality=" + height,
                MediaStreamType.VIDEO_AUDIO,
                "h264",
                width,
                height,
                30.0,
                null,
                null,
                null,
                nativeIsDefault,
                false
        ));

        // Add 1080p as default if native was 4K / 1440p
        if (height > 1080) {
            int w1080 = ((int) Math.round((double) width * 1080 / height) + 1) & ~1;
            streams.add(new MediaStream(proxiedUrl + "&quality=1080", MediaStreamType.VIDEO_AUDIO, "h264", w1080, 1080, 30.0, null, null, null, true, false));
        }

        // Add proportional quality options preserving exact aspect ratio (e.g. 1.43:1 -> 1544x1080, 1030x720, 686x480, 514x360)
        if (height >= 1080) {
            int w720 = ((int) Math.round((double) width * 720 / height) + 1) & ~1;
            int w480 = ((int) Math.round((double) width * 480 / height) + 1) & ~1;
            int w360 = ((int) Math.round((double) width * 360 / height) + 1) & ~1;
            streams.add(new MediaStream(proxiedUrl + "&quality=720", MediaStreamType.VIDEO_AUDIO, "h264", w720, 720, 30.0, null, null, null, false, false));
            streams.add(new MediaStream(proxiedUrl + "&quality=480", MediaStreamType.VIDEO_AUDIO, "h264", w480, 480, 30.0, null, null, null, false, false));
            streams.add(new MediaStream(proxiedUrl + "&quality=360", MediaStreamType.VIDEO_AUDIO, "h264", w360, 360, 30.0, null, null, null, false, false));
        } else if (height >= 720) {
            int w480 = ((int) Math.round((double) width * 480 / height) + 1) & ~1;
            int w360 = ((int) Math.round((double) width * 360 / height) + 1) & ~1;
            streams.add(new MediaStream(proxiedUrl + "&quality=480", MediaStreamType.VIDEO_AUDIO, "h264", w480, 480, 30.0, null, null, null, false, false));
            streams.add(new MediaStream(proxiedUrl + "&quality=360", MediaStreamType.VIDEO_AUDIO, "h264", w360, 360, 30.0, null, null, null, false, false));
        }

        MediaMetadata metadata = new MediaMetadata(
                title,
                "Google Drive",
                durationMs > 0 ? durationMs : null,
                null,
                null,
                null,
                null
        );

        return new ResolvedMedia(
                streams,
                metadata,
                false,
                true, // isSeekable
                Collections.emptyList()
        );
    }

    /**
     * Lightweight server-side duration probe that discovers video duration (in milliseconds)
     * without starting a local loopback streaming proxy socket.
     * Used by server-side coordinators (Fabric, Forge, NeoForge, Paper/Spigot/Folia) to trigger
     * DreamDisplays' 5-second buffer hold and synchronized timeline across all players.
     */
    public static long probeDurationMs(String fileId) {
        if (fileId == null || fileId.isBlank()) {
            return 0L;
        }
        // Tier 1: Google Workspace Video Playback API duration metadata
        try {
            String apiKey = resolvePlaybackApiKey(fileId, false);
            if (apiKey != null && !apiKey.isBlank()) {
                String apiUrl = GoogleDriveUrlHelper.toApiPlaybackUrl(fileId, apiKey);
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(apiUrl))
                        .timeout(Duration.ofSeconds(8))
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                        .header("Referer", "https://drive.google.com/")
                        .GET()
                        .build();
                HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200 && response.body() != null) {
                    String durationStr = extractJsonString(response.body(), "duration");
                    if (durationStr != null) {
                        double sec = Double.parseDouble(durationStr.replace("s", "").trim());
                        long durMs = (long) (sec * 1000.0);
                        if (durMs > 0L) {
                            return durMs;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}

        // Tier 2: Direct download confirmation bypass + container header/tail probe
        try {
            String finalDirectUrl = resolveDirectDownloadUrl(fileId);
            MediaContainerProbe.ContainerInfo containerInfo = MediaContainerProbe.probe(finalDirectUrl);
            if (containerInfo != null && containerInfo.durationMs() > 0L) {
                return containerInfo.durationMs();
            }
        } catch (Exception e) {
            LOGGER.debug("[GDrive Addon] Server duration probe note for {}: {}", fileId, e.getMessage());
        }

        // Fallback: View page embedded duration
        return extractDurationFromViewPage(fileId);
    }

    /**
     * Tier 3: yt-dlp fallback with canonical Google Drive URL.
     * Invoked reflectively so server-only platforms (e.g. Paper) compile and run without client extractor classes.
     */
    private static ResolvedMedia resolveViaYtDlp(String fileId) {
        try {
            Class<?> helper = Class.forName("com.dreamdisplays.addon.gdrive.GoogleDriveYtDlpFallback");
            java.lang.reflect.Method m = helper.getDeclaredMethod("resolve", String.class);
            m.setAccessible(true);
            return (ResolvedMedia) m.invoke(null, fileId);
        } catch (Throwable t) {
            LOGGER.debug("[GDrive Addon] YtDlp fallback unavailable: {}", t.getMessage());
            return null;
        }
    }

    // --- Lightweight JSON Helper Functions ---

    private static String extractJsonString(String json, String key) {
        int keyIdx = json.indexOf("\"" + key + "\":");
        if (keyIdx < 0) return null;
        return extractJsonStringAt(json, keyIdx + key.length() + 3);
    }

    private static String extractJsonStringAt(String json, int startIdx) {
        int quoteStart = json.indexOf('"', startIdx);
        if (quoteStart < 0) return null;
        int quoteEnd = quoteStart + 1;
        while (quoteEnd < json.length()) {
            if (json.charAt(quoteEnd) == '"' && json.charAt(quoteEnd - 1) != '\\') {
                break;
            }
            quoteEnd++;
        }
        if (quoteEnd > quoteStart && quoteEnd <= json.length()) {
            return json.substring(quoteStart + 1, quoteEnd);
        }
        return null;
    }

    private static int extractInt(String json, String key, int defaultVal) {
        int keyIdx = json.indexOf("\"" + key + "\":");
        if (keyIdx < 0) return defaultVal;
        int start = keyIdx + key.length() + 3;
        while (start < json.length() && Character.isWhitespace(json.charAt(start))) start++;
        int end = start;
        while (end < json.length() && (Character.isDigit(json.charAt(end)) || json.charAt(end) == '-')) end++;
        if (end > start) {
            try {
                return Integer.parseInt(json.substring(start, end));
            } catch (Exception ignored) {}
        }
        return defaultVal;
    }

    private static double extractDouble(String json, String key, double defaultVal) {
        int keyIdx = json.indexOf("\"" + key + "\":");
        if (keyIdx < 0) return defaultVal;
        int start = keyIdx + key.length() + 3;
        while (start < json.length() && Character.isWhitespace(json.charAt(start))) start++;
        int end = start;
        while (end < json.length() && (Character.isDigit(json.charAt(end)) || json.charAt(end) == '.')) end++;
        if (end > start) {
            try {
                return Double.parseDouble(json.substring(start, end));
            } catch (Exception ignored) {}
        }
        return defaultVal;
    }

    private static long extractDurationFromViewPage(String fileId) {
        try {
            String viewUrl = GoogleDriveUrlHelper.toCanonicalViewUrl(fileId);
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(viewUrl))
                    .timeout(Duration.ofSeconds(6))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                    .GET()
                    .build();
            HttpResponse<String> resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200 && resp.body() != null) {
                Matcher m = DURATION_MILLIS_PATTERN.matcher(resp.body());
                if (m.find()) {
                    long parsed = Long.parseLong(m.group(1));
                    if (parsed > 0) return parsed;
                }
            }
        } catch (Exception ignored) {}
        return 0L;
    }
}
