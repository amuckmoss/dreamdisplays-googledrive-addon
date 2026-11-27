package com.dreamdisplays.addon.gdrive;

import com.dreamdisplays.api.media.source.MediaSource;
import com.dreamdisplays.api.media.source.ResolvedMedia;
import com.dreamdisplays.api.media.stream.MediaStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class GoogleDriveAddonTest {

    @Test
    @DisplayName("Test Google Drive URL detection and file ID extraction across all URL formats")
    void testGoogleDriveUrlHelper() {
        String url1 = "https://drive.google.com/file/d/1vXYZ1234567890abcdef_ABC/view?usp=sharing";
        String url2 = "https://drive.google.com/file/d/1vXYZ1234567890abcdef_ABC/preview";
        String url3 = "https://drive.google.com/open?id=1vXYZ1234567890abcdef_ABC";
        String url4 = "https://drive.google.com/uc?id=1vXYZ1234567890abcdef_ABC&export=download";
        String url5 = "https://drive.usercontent.google.com/download?id=1vXYZ1234567890abcdef_ABC&export=download&confirm=t";
        String url6 = "https://docs.google.com/file/d/1vXYZ1234567890abcdef_ABC/edit";

        assertTrue(GoogleDriveUrlHelper.isGoogleDriveUrl(url1));
        assertTrue(GoogleDriveUrlHelper.isGoogleDriveUrl(url2));
        assertTrue(GoogleDriveUrlHelper.isGoogleDriveUrl(url3));
        assertTrue(GoogleDriveUrlHelper.isGoogleDriveUrl(url4));
        assertTrue(GoogleDriveUrlHelper.isGoogleDriveUrl(url5));
        assertTrue(GoogleDriveUrlHelper.isGoogleDriveUrl(url6));

        assertEquals("1vXYZ1234567890abcdef_ABC", GoogleDriveUrlHelper.extractFileId(url1));
        assertEquals("1vXYZ1234567890abcdef_ABC", GoogleDriveUrlHelper.extractFileId(url2));
        assertEquals("1vXYZ1234567890abcdef_ABC", GoogleDriveUrlHelper.extractFileId(url3));
        assertEquals("1vXYZ1234567890abcdef_ABC", GoogleDriveUrlHelper.extractFileId(url4));
        assertEquals("1vXYZ1234567890abcdef_ABC", GoogleDriveUrlHelper.extractFileId(url5));
        assertEquals("1vXYZ1234567890abcdef_ABC", GoogleDriveUrlHelper.extractFileId(url6));

        // Test Non-Google Drive URLs
        String youtubeUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ";
        String twitchUrl = "https://www.twitch.tv/shroud";
        String directMp4 = "https://example.com/video.mp4";

        assertFalse(GoogleDriveUrlHelper.isGoogleDriveUrl(youtubeUrl));
        assertFalse(GoogleDriveUrlHelper.isGoogleDriveUrl(twitchUrl));
        assertFalse(GoogleDriveUrlHelper.isGoogleDriveUrl(directMp4));

        assertNull(GoogleDriveUrlHelper.extractFileId(youtubeUrl));
        assertNull(GoogleDriveUrlHelper.extractFileId(twitchUrl));
        assertNull(GoogleDriveUrlHelper.extractFileId(directMp4));
    }

    @Test
    @DisplayName("Verify GoogleDriveResolver priority and isolation from other platforms")
    void testGoogleDriveResolverIsolation() {
        GoogleDriveResolver resolver = GoogleDriveResolver.INSTANCE;

        // Priority must be 100 to precede DirectStreamResolver (20) and NewPipeResolver (10)
        assertEquals(100, resolver.getPriority());

        // YouTube must NOT be intercepted by GoogleDriveResolver
        MediaSource ytSource = MediaSource.Companion.from("https://www.youtube.com/watch?v=dQw4w9WgXcQ");
        assertFalse(resolver.canResolve(ytSource), "GoogleDriveResolver must NOT claim YouTube videos");

        // Twitch must NOT be intercepted
        MediaSource twitchSource = MediaSource.Companion.from("https://www.twitch.tv/shroud");
        assertFalse(resolver.canResolve(twitchSource), "GoogleDriveResolver must NOT claim Twitch streams");

        // Vimeo must NOT be intercepted
        MediaSource vimeoSource = MediaSource.Companion.from("https://vimeo.com/12345678");
        assertFalse(resolver.canResolve(vimeoSource), "GoogleDriveResolver must NOT claim Vimeo videos");

        // Google Drive links MUST be intercepted
        MediaSource driveSource1 = MediaSource.Companion.from("https://drive.google.com/file/d/1vXYZ1234567890abcdef_ABC/view?usp=sharing");
        assertTrue(resolver.canResolve(driveSource1), "GoogleDriveResolver must claim Google Drive links");

        MediaSource driveSource2 = MediaSource.Companion.from("https://drive.usercontent.google.com/download?id=1vXYZ1234567890abcdef_ABC&export=download&confirm=t");
        assertTrue(resolver.canResolve(driveSource2), "GoogleDriveResolver must claim drive.usercontent.google.com links");
    }

    @Test
    @DisplayName("Verify canonical URL construction")
    void testCanonicalUrls() throws Exception {
        String fileId = "1aBcDeFgHiJkLmNoPqRsTuVwXyZ123456";
        assertEquals("https://drive.google.com/file/d/1aBcDeFgHiJkLmNoPqRsTuVwXyZ123456/view",
                GoogleDriveUrlHelper.toCanonicalViewUrl(fileId));
        assertEquals("https://drive.google.com/file/d/1aBcDeFgHiJkLmNoPqRsTuVwXyZ123456/preview",
                GoogleDriveUrlHelper.toPreviewUrl(fileId));
        assertEquals("https://drive.google.com/uc?id=" + fileId + "&export=download",
                GoogleDriveUrlHelper.toDirectDownloadUrl(fileId));
        assertEquals("https://drive.usercontent.google.com/download?id=" + fileId + "&export=download&confirm=t&uuid=my-uuid",
                GoogleDriveUrlHelper.toAuthorizedDownloadUrl(fileId, "t", "my-uuid"));
        String apiUrl = GoogleDriveUrlHelper.toApiPlaybackUrl(fileId, "runtime_extracted_public_key_example_123");
        assertTrue(apiUrl.contains(fileId));
        assertTrue(apiUrl.contains("key=runtime_extracted_public_key_example_123"));

        // Verify runtime key extraction from preview/view configJson HTML
        String mockPreviewHtml = "...[\"sample\",null,[null,null,null,null,null,\"MockRuntimeKeyExample1234567890ABCDEFG\",\"https://workspacevideo-pa.googleapis.com\",null]]...";
        assertEquals("MockRuntimeKeyExample1234567890ABCDEFG",
                GoogleDriveUrlHelper.extractPlaybackApiKey(mockPreviewHtml));

        // Verify zero hardcoded Google API key literals exist anywhere in src/
        java.util.regex.Pattern secretPattern = java.util.regex.Pattern.compile("A" + "Iza[0-9A-Za-z_-]{20,}");
        java.nio.file.Path srcRoot = java.nio.file.Paths.get("src");
        try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(srcRoot)) {
            for (java.nio.file.Path p : walk.filter(java.nio.file.Files::isRegularFile).toList()) {
                if (p.toString().endsWith(".java")) {
                    String content = java.nio.file.Files.readString(p);
                    assertFalse(secretPattern.matcher(content).find(),
                            "Hardcoded Google API key literal detected in " + p);
                }
            }
        }
    }

    @Test
    @DisplayName("Verify ISO-BMFF box parsing for exact duration and dimensions")
    void testIsoBmffParsing() throws Exception {
        // Construct a synthetic MP4 header with moov -> mvhd (timescale=1000, duration=154320ms) and moov -> trak -> tkhd (1920x1080)
        int timescale = 1000;
        int duration = 154320; // 154.32 seconds

        // mvhd payload: version(1), flags(3), creation(4), mod(4), timescale(4), duration(4)
        ByteBuffer mvhdPayload = ByteBuffer.allocate(24).order(ByteOrder.BIG_ENDIAN);
        mvhdPayload.put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0);
        mvhdPayload.putInt(0); // creation
        mvhdPayload.putInt(0); // mod
        mvhdPayload.putInt(timescale);
        mvhdPayload.putInt(duration);

        byte[] mvhdBox = wrapBox("mvhd", mvhdPayload.array());

        // tkhd payload: version(1), flags(3), creation(4), mod(4), trackId(4), reserved(4), duration(4), reserved(8), layer(2), alt(2), vol(2), res(2), matrix(36), width(4), height(4)
        ByteBuffer tkhdPayload = ByteBuffer.allocate(84).order(ByteOrder.BIG_ENDIAN);
        tkhdPayload.put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0);
        tkhdPayload.putInt(0).putInt(0).putInt(1).putInt(0).putInt(duration).putLong(0);
        tkhdPayload.putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0);
        tkhdPayload.put(new byte[36]); // matrix
        tkhdPayload.putInt(1920 << 16); // width 1920.0
        tkhdPayload.putInt(1080 << 16); // height 1080.0

        byte[] tkhdBox = wrapBox("tkhd", tkhdPayload.array());
        byte[] trakBox = wrapBox("trak", tkhdBox);

        // moov box wraps mvhd and trak
        byte[] moovContent = concat(mvhdBox, trakBox);
        byte[] moovBox = wrapBox("moov", moovContent);

        // ftyp box
        byte[] ftypBox = wrapBox("ftyp", "isomiso2mp41".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        byte[] mp4Header = concat(ftypBox, moovBox);

        // Invoke parseIsoBmff via reflection
        Method method = MediaContainerProbe.class.getDeclaredMethod("parseIsoBmff", byte[].class, String.class, long.class, boolean.class);
        method.setAccessible(true);
        MediaContainerProbe.ContainerInfo info = (MediaContainerProbe.ContainerInfo) method.invoke(null, mp4Header, "http://dummy", (long) mp4Header.length, true);

        assertNotNull(info);
        assertEquals(154320L, info.durationMs());
        assertEquals(1920, info.width());
        assertEquals(1080, info.height());
        assertTrue(info.isSeekable());
        assertEquals("mp4", info.format());
    }

    @Test
    @DisplayName("Verify Google Workspace Video Playback API response parsing")
    void testPlaybackApiResponseParsing() throws Exception {
        String sampleJson = """
                {
                  "mediaMetadata": {
                    "title": "Epic_Adventure_Video.mp4",
                    "duration": "245.5s"
                  },
                  "thumbnails": [
                    { "url": "https://lh3.googleusercontent.com/thumb123", "width": 1280, "height": 720 }
                  ],
                  "mediaStreamingData": {
                    "formatStreamingData": {
                      "progressiveTranscodes": [
                        {
                          "url": "https://rr1---sn-abc.googlevideo.com/videoplayback?itag=37",
                          "itag": 37,
                          "transcodeMetadata": {
                            "mimeType": "video/mp4",
                            "width": 1920,
                            "height": 1080,
                            "videoFps": 60,
                            "videoCodecString": "avc1.64002a",
                            "audioCodecString": "mp4a.40.2"
                          }
                        },
                        {
                          "url": "https://rr1---sn-abc.googlevideo.com/videoplayback?itag=22",
                          "itag": 22,
                          "transcodeMetadata": {
                            "mimeType": "video/mp4",
                            "width": 1280,
                            "height": 720,
                            "videoFps": 30,
                            "videoCodecString": "avc1.64001f",
                            "audioCodecString": "mp4a.40.2"
                          }
                        },
                        {
                          "url": "https://rr1---sn-abc.googlevideo.com/videoplayback?itag=18",
                          "itag": 18,
                          "transcodeMetadata": {
                            "mimeType": "video/mp4",
                            "width": 640,
                            "height": 360,
                            "videoFps": 30,
                            "videoCodecString": "avc1.42001e",
                            "audioCodecString": "mp4a.40.2"
                          }
                        }
                      ]
                    }
                  }
                }
                """;

        Method parseMethod = GoogleDriveApiClient.class.getDeclaredMethod("parsePlaybackApiResponse", String.class, String.class);
        parseMethod.setAccessible(true);
        ResolvedMedia media = (ResolvedMedia) parseMethod.invoke(null, sampleJson, "testFileId123");

        assertNotNull(media);
        assertEquals("Epic_Adventure_Video.mp4", media.getMetadata().getTitle());
        assertEquals(245500L, media.getMetadata().getDurationMs());
        assertFalse(media.isLive());
        assertTrue(media.isSeekable());

        List<MediaStream> streams = media.getStreams();
        assertEquals(3, streams.size(), "Should extract 3 distinct progressive quality streams");

        // Must be sorted highest to lowest quality
        assertEquals(1080, streams.get(0).getHeight());
        assertEquals(1920, streams.get(0).getWidth());
        assertEquals(60.0, streams.get(0).getFps());

        assertEquals(720, streams.get(1).getHeight());
        assertEquals(1280, streams.get(1).getWidth());

        assertEquals(360, streams.get(2).getHeight());
        assertEquals(640, streams.get(2).getWidth());

        // Verify that streams are properly routed through loopback proxy to avoid 403 Forbidden
        assertTrue(streams.get(0).getUrl().startsWith("http://127.0.0.1:"));
        assertTrue(streams.get(0).getUrl().contains("/gdrive/stream?token="));
    }

    @Test
    @DisplayName("Verify GoogleDriveStreamProxy loopback serving and range request handling")
    void testGoogleDriveStreamProxy() throws Exception {
        GoogleDriveStreamProxy proxy = GoogleDriveStreamProxy.getInstance();
        int port = proxy.ensureStarted();
        assertTrue(port > 0, "Proxy port must be allocated");

        byte[] fakeVideoHead = new byte[1024];
        for (int i = 0; i < fakeVideoHead.length; i++) {
            fakeVideoHead[i] = (byte) (i & 0xFF);
        }

        String streamUrl = proxy.registerStream(
                "testFile123",
                "https://dummy.example.com/video.mp4",
                "https://dummy.example.com/download",
                1024,
                "video/mp4",
                fakeVideoHead
        );

        assertTrue(streamUrl.startsWith("http://127.0.0.1:" + port + "/gdrive/stream?token="));

        // Test HEAD request
        java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient();
        java.net.http.HttpRequest headReq = java.net.http.HttpRequest.newBuilder()
                .uri(java.net.URI.create(streamUrl))
                .method("HEAD", java.net.http.HttpRequest.BodyPublishers.noBody())
                .build();

        java.net.http.HttpResponse<Void> headResp = client.send(headReq, java.net.http.HttpResponse.BodyHandlers.discarding());
        assertEquals(200, headResp.statusCode());
        assertEquals("video/mp4", headResp.headers().firstValue("content-type").orElse(""));
        assertEquals("bytes", headResp.headers().firstValue("accept-ranges").orElse(""));

        // Test GET with Range request (bytes=10-29)
        java.net.http.HttpRequest rangeReq = java.net.http.HttpRequest.newBuilder()
                .uri(java.net.URI.create(streamUrl))
                .header("Range", "bytes=10-29")
                .GET()
                .build();

        java.net.http.HttpResponse<byte[]> rangeResp = client.send(rangeReq, java.net.http.HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(206, rangeResp.statusCode());
        assertEquals(20, rangeResp.body().length);
        assertEquals(10, rangeResp.body()[0] & 0xFF);
        assertEquals(29, rangeResp.body()[19] & 0xFF);
        assertEquals("bytes 10-29/1024", rangeResp.headers().firstValue("content-range").orElse(""));
    }

    @Test
    @DisplayName("Verify AVI RIFF container parsing for any video format support")
    void testAviParsing() throws Exception {
        ByteBuffer buf = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        buf.putInt(64); // file size - 8
        buf.put("AVI ".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        buf.put("LIST".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        buf.putInt(44);
        buf.put("hdrl".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        buf.put("avih".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        buf.putInt(36); // avih payload size
        buf.putInt(33333); // 33.333ms per frame (~30 fps)
        buf.putInt(0); // maxBytesPerSec
        buf.putInt(0); // padding
        buf.putInt(0); // flags
        buf.putInt(900); // 900 frames = ~30 seconds = 29999ms
        buf.putInt(0); // initialFrames
        buf.putInt(1); // streams
        buf.putInt(0); // suggestedBufferSize
        buf.putInt(1280); // width
        buf.putInt(720); // height

        Method method = MediaContainerProbe.class.getDeclaredMethod("parseAvi", byte[].class, boolean.class);
        method.setAccessible(true);
        MediaContainerProbe.ContainerInfo info = (MediaContainerProbe.ContainerInfo) method.invoke(null, buf.array(), true);

        assertNotNull(info);
        assertEquals(29999L, info.durationMs());
        assertEquals(1280, info.width());
        assertEquals(720, info.height());
        assertEquals("avi", info.format());
    }

    @Test
    @DisplayName("Verify MediaHostGuardMixin loopback and proxy allowance")
    void testMediaHostGuardAllowance() throws Exception {
        Class<?> mixinClass = Class.forName("com.dreamdisplays.addon.gdrive.mixin.MediaHostGuardMixin");
        Method method = mixinClass.getDeclaredMethod("isLoopbackOrProxy", String.class);
        method.setAccessible(true);

        assertTrue((boolean) method.invoke(null, "http://127.0.0.1:54321/gdrive/stream?token=abc"));
        assertTrue((boolean) method.invoke(null, "http://localhost:54321/gdrive/stream?token=abc"));
        assertTrue((boolean) method.invoke(null, "http://127.0.0.1:8080/test"));
        assertTrue((boolean) method.invoke(null, "http://localhost:8080/test"));
        assertTrue((boolean) method.invoke(null, "/gdrive/stream?token=xyz"));

        assertFalse((boolean) method.invoke(null, "https://drive.google.com/file/d/123/view"));
        assertFalse((boolean) method.invoke(null, "https://www.youtube.com/watch?v=123"));
        assertFalse((boolean) method.invoke(null, "https://192.168.1.100/video.mp4"));
        assertFalse((boolean) method.invoke(null, "https://10.0.0.1/video.mp4"));
    }

    @Test
    @DisplayName("Verify concurrent request coalescing and continuous lookahead streaming")
    void testConcurrentStreamingAndCoalescing() throws Exception {
        GoogleDriveStreamProxy proxy = GoogleDriveStreamProxy.getInstance();
        byte[] dummyHead = new byte[1024];
        for (int i = 0; i < dummyHead.length; i++) {
            dummyHead[i] = (byte) (i % 256);
        }

        String url = proxy.registerStream("coalesceTestFile", "https://example.com/dummy", null, 1024, "video/mp4", dummyHead);

        java.net.http.HttpClient client = java.net.http.HttpClient.newHttpClient();
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);

        java.util.concurrent.Future<java.net.http.HttpResponse<byte[]>> f1 = pool.submit(() ->
                client.send(java.net.http.HttpRequest.newBuilder().uri(java.net.URI.create(url)).GET().build(),
                        java.net.http.HttpResponse.BodyHandlers.ofByteArray())
        );

        java.util.concurrent.Future<java.net.http.HttpResponse<byte[]>> f2 = pool.submit(() ->
                client.send(java.net.http.HttpRequest.newBuilder().uri(java.net.URI.create(url)).GET().build(),
                        java.net.http.HttpResponse.BodyHandlers.ofByteArray())
        );

        java.net.http.HttpResponse<byte[]> r1 = f1.get();
        java.net.http.HttpResponse<byte[]> r2 = f2.get();

        assertEquals(200, r1.statusCode());
        assertEquals(200, r2.statusCode());
        assertEquals(1024, r1.body().length);
        assertEquals(1024, r2.body().length);
        assertArrayEquals(r1.body(), r2.body());
        pool.shutdown();
    }

    @Test
    @DisplayName("Verify block-aligned 4 MB chunking and paced lookahead buffer limit")
    void testBlockAlignedChunkingAndPacing() {
        assertEquals(4L * 1024L * 1024L, GoogleDriveStreamProxy.BLOCK_SIZE);
        assertEquals(20L * 1024L * 1024L, GoogleDriveStreamProxy.MAX_BUFFER_AHEAD_BYTES);
    }

    @Test
    @DisplayName("Verify parseTailMoov extracts duration and dimensions from tail bytes")
    void testTailMoovParsing() throws Exception {
        // Build mvhd: timescale 1000, duration 60000 (60s)
        ByteBuffer mvhd = ByteBuffer.allocate(24).order(ByteOrder.BIG_ENDIAN);
        mvhd.put((byte) 0); // version
        mvhd.put(new byte[3]); // flags
        mvhd.putInt(0); // create
        mvhd.putInt(0); // mod
        mvhd.putInt(1000); // timescale
        mvhd.putInt(60000); // duration = 60s
        byte[] mvhdBox = wrapBox("mvhd", mvhd.array());

        // Build tkhd: 1920x1080
        ByteBuffer tkhd = ByteBuffer.allocate(84).order(ByteOrder.BIG_ENDIAN);
        tkhd.put((byte) 0);
        tkhd.position(80 - 8);
        tkhd.putInt(1920 << 16);
        tkhd.putInt(1080 << 16);
        byte[] tkhdBox = wrapBox("tkhd", tkhd.array());
        byte[] trakBox = wrapBox("trak", tkhdBox);

        byte[] moovPayload = concat(mvhdBox, trakBox);
        byte[] moovBox = wrapBox("moov", moovPayload);

        // Prepend random dummy mdat bytes before moov
        byte[] dummyMdat = new byte[256];
        byte[] tailBuffer = concat(dummyMdat, moovBox);

        Method method = MediaContainerProbe.class.getDeclaredMethod("parseTailMoov", byte[].class, boolean.class);
        method.setAccessible(true);
        MediaContainerProbe.ContainerInfo info = (MediaContainerProbe.ContainerInfo) method.invoke(null, tailBuffer, true);

        assertNotNull(info);
        assertEquals(60000L, info.durationMs());
        assertEquals(1920, info.width());
        assertEquals(1080, info.height());
    }

    @Test
    @DisplayName("Verify odd dimension normalization for 1.43:1 (1543x1080 -> 1544x1080) for NV12 & HW decoders")
    void testOddDimensionNormalization1543x1080() throws Exception {
        int timescale = 1000;
        int duration = 90000;

        ByteBuffer mvhdPayload = ByteBuffer.allocate(24).order(ByteOrder.BIG_ENDIAN);
        mvhdPayload.putInt(0).putInt(0).putInt(0).putInt(timescale).putInt(duration);
        byte[] mvhdBox = wrapBox("mvhd", mvhdPayload.array());

        // tkhd with odd width 1543 (IMAX 1.43:1) and height 1080
        ByteBuffer tkhdPayload = ByteBuffer.allocate(84).order(ByteOrder.BIG_ENDIAN);
        tkhdPayload.put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0);
        tkhdPayload.putInt(0).putInt(0).putInt(1).putInt(0).putInt(duration).putLong(0);
        tkhdPayload.putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0);
        tkhdPayload.put(new byte[36]);
        tkhdPayload.putInt(1543 << 16); // width 1543 (odd)
        tkhdPayload.putInt(1080 << 16); // height 1080
        byte[] tkhdBox = wrapBox("tkhd", tkhdPayload.array());
        byte[] trakBox = wrapBox("trak", tkhdBox);

        byte[] moovContent = concat(mvhdBox, trakBox);
        byte[] moovBox = wrapBox("moov", moovContent);
        byte[] ftypBox = wrapBox("ftyp", "isomiso2mp41".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        byte[] mp4Header = concat(ftypBox, moovBox);

        Method method = MediaContainerProbe.class.getDeclaredMethod("parseIsoBmff", byte[].class, String.class, long.class, boolean.class);
        method.setAccessible(true);
        MediaContainerProbe.ContainerInfo info = (MediaContainerProbe.ContainerInfo) method.invoke(null, mp4Header, "http://dummy", (long) mp4Header.length, true);

        assertNotNull(info);
        // Width must be normalized to an even number (1544) to prevent NV12 chroma subsampling crash
        assertEquals(1544, info.width(), "Odd width 1543 must be normalized to 1544");
        assertEquals(1080, info.height(), "Height must be 1080");
        assertEquals(0, info.width() % 2, "Width must be even");
        assertEquals(0, info.height() % 2, "Height must be even");
    }

    @Test
    @DisplayName("Verify dynamic uuid and confirm extraction from Google Drive virus confirmation form")
    void testExtractBypassUrlWithDynamicUuid() {
        String html = "<!DOCTYPE html><html><head><title>Google Drive - Virus scan warning</title></head><body>"
                + "<form id=\"download-form\" action=\"https://drive.usercontent.google.com/download\" method=\"get\">"
                + "<input type=\"submit\" id=\"uc-download-link\" value=\"Download anyway\"/>"
                + "<input type=\"hidden\" name=\"id\" value=\"16ViPLBPh6FZlUMNTqwCVeXwOp_qfqBLc\">"
                + "<input type=\"hidden\" name=\"export\" value=\"download\">"
                + "<input type=\"hidden\" name=\"confirm\" value=\"t\">"
                + "<input type=\"hidden\" name=\"uuid\" value=\"a5726512-50fe-4133-b6f6-0a0ff76239bd\">"
                + "</form></body></html>";

        String bypassUrl = GoogleDriveApiClient.extractBypassUrl(html, "16ViPLBPh6FZlUMNTqwCVeXwOp_qfqBLc");
        assertNotNull(bypassUrl);
        assertTrue(bypassUrl.startsWith("https://drive.usercontent.google.com/download"));
        assertTrue(bypassUrl.contains("id=16ViPLBPh6FZlUMNTqwCVeXwOp_qfqBLc"));
        assertTrue(bypassUrl.contains("confirm=t"));
        assertTrue(bypassUrl.contains("uuid=a5726512-50fe-4133-b6f6-0a0ff76239bd"));
    }

    @Test
    @DisplayName("Verify adaptive transcodes separates video and audio streams correctly")
    void testAdaptiveTranscodesSeparation() throws Exception {
        String json = "{\n" +
                "  \"mediaStreamingData\": {\n" +
                "    \"formatStreamingData\": {\n" +
                "      \"adaptiveTranscodes\": [\n" +
                "        {\n" +
                "          \"url\": \"https://redirector.googlevideo.com/videoplayback?id=123&itag=137\",\n" +
                "          \"transcodeMetadata\": {\n" +
                "            \"width\": 1620,\n" +
                "            \"height\": 1080,\n" +
                "            \"videoCodecString\": \"avc1.640028\",\n" +
                "            \"videoFps\": 30.0,\n" +
                "            \"bitrate\": 4000000\n" +
                "          }\n" +
                "        },\n" +
                "        {\n" +
                "          \"url\": \"https://redirector.googlevideo.com/videoplayback?id=123&itag=140\",\n" +
                "          \"transcodeMetadata\": {\n" +
                "            \"audioCodecString\": \"mp4a.40.2\",\n" +
                "            \"bitrate\": 128000\n" +
                "          }\n" +
                "        }\n" +
                "      ]\n" +
                "    }\n" +
                "  }\n" +
                "}";

        Method method = GoogleDriveApiClient.class.getDeclaredMethod("extractProgressiveStreams", String.class, List.class, String.class, String.class);
        method.setAccessible(true);
        List<MediaStream> streams = new ArrayList<>();
        method.invoke(null, json, streams, "dummyFileId", "http://fallback");

        assertEquals(2, streams.size(), "Must extract both video and audio streams");

        MediaStream video = streams.stream().filter(s -> s.getType() == com.dreamdisplays.api.media.stream.MediaStreamType.VIDEO).findFirst().orElse(null);
        MediaStream audio = streams.stream().filter(s -> s.getType() == com.dreamdisplays.api.media.stream.MediaStreamType.AUDIO).findFirst().orElse(null);

        assertNotNull(video, "Video-only stream must be classified as VIDEO");
        assertEquals(1080, video.getHeight());
        assertNotNull(audio, "Audio-only stream must be classified as AUDIO");
        assertEquals("mp4a.40.2", audio.getCodec());
    }

    @Test
    @DisplayName("Test Google Drive direct URL resolution and Quota Exceeded handling")
    void testResolveDirectDownloadRealUrl() throws Exception {
        // 1. Deterministic test: Quota exceeded HTML detection via local loopback server
        try (java.net.ServerSocket mockServer = new java.net.ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))) {
            int port = mockServer.getLocalPort();
            Thread serverThread = new Thread(() -> {
                try (java.net.Socket s = mockServer.accept()) {
                    s.getInputStream().read(new byte[1024]);
                    String html = "<html><head><title>Google Drive - Quota exceeded</title></head>"
                            + "<body>Too many users have viewed or downloaded this file recently.</body></html>";
                    String resp = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=UTF-8\r\nContent-Length: "
                            + html.length() + "\r\nConnection: close\r\n\r\n" + html;
                    s.getOutputStream().write(resp.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    s.getOutputStream().flush();
                } catch (Exception ignored) {}
            });
            serverThread.setDaemon(true);
            serverThread.start();

            GoogleDriveStreamProxy.StreamEntry quotaEntry = new GoogleDriveStreamProxy.StreamEntry(
                    "quota_test",
                    "http://127.0.0.1:" + port + "/quota",
                    "http://127.0.0.1:" + port + "/quota",
                    0,
                    "video/mp4",
                    null
            );
            GoogleDriveStreamProxy.Chunk chunk = GoogleDriveStreamProxy.getInstance().fetchBlock(quotaEntry, 0, 0);
            assertEquals(403, chunk.status(), "Quota exceeded HTML must return HTTP 403 instead of corrupting FFmpeg");
            String body = new String(chunk.bytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(body.contains("Make a copy"), "Quota error must guide user to make a copy: " + body);
        }

        // 2. Direct download URL resolution check (uses synthetic ID to keep repo clean)
        String syntheticFileId = "dummy_quota_test_file_id_12345";
        try {
            String resolved = GoogleDriveApiClient.resolveDirectDownloadUrl(syntheticFileId);
            assertNotNull(resolved);
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("quota exceeded") || e.getMessage().contains("Make a copy"),
                    "Error must guide user to make a copy in Google Drive: " + e.getMessage());
        }
    }

    @Test
    @DisplayName("Verify Addon v1.0.1 branding, Mixin static/instance correctness, and all 19 multi-platform JARs")
    void testVersionAndMultiPlatformIntegrity() throws Exception {
        // 1. Verify @Addon metadata updated to 1.0.1 and DreamDisplays-GDrive-PlayBack-Addon
        com.dreamdisplays.api.addon.Addon clientMeta = GoogleDriveAddon.class.getAnnotation(com.dreamdisplays.api.addon.Addon.class);
        assertNotNull(clientMeta);
        assertEquals("DreamDisplays-GDrive-PlayBack-Addon", clientMeta.name());
        assertEquals("1.0.1", clientMeta.version());

        com.dreamdisplays.api.addon.Addon serverMeta = GoogleDriveServerAddon.class.getAnnotation(com.dreamdisplays.api.addon.Addon.class);
        assertNotNull(serverMeta);
        assertEquals("DreamDisplays-GDrive-PlayBack-Addon (Server)", serverMeta.name());
        assertEquals("1.0.1", serverMeta.version());

        // 2. Verify TimelineFollowerMixin separates static vs instance handlers (Forge Mixin 0.8.5+ compatibility)
        Class<?> tfMixin = Class.forName("com.dreamdisplays.addon.gdrive.mixin.TimelineFollowerMixin");
        Method staticHandler = tfMixin.getDeclaredMethod("gdrive$expandCatchUpToleranceStatic", long.class);
        Method instanceHandler = tfMixin.getDeclaredMethod("gdrive$expandCatchUpToleranceInstance", long.class);
        assertTrue(java.lang.reflect.Modifier.isStatic(staticHandler.getModifiers()),
                "applyPending$lambda$0 handler must be static");
        assertFalse(java.lang.reflect.Modifier.isStatic(instanceHandler.getModifiers()),
                "learnFromLanding handler must be non-static");

        // 3. Verify all 19 JARs exist in FinalBuildsFor1.10.0DreamDisplays with exact descriptors and zero leaked stubs
        java.io.File outDir = new java.io.File("FinalBuildsFor1.10.0DreamDisplays");
        assertTrue(outDir.isDirectory(), "FinalBuildsFor1.10.0DreamDisplays directory must exist");

        String[] expectedJars = {
                "DreamDisplays-GDrive-PlayBack-Addon-fabric-1.18.2-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-fabric-1.19.4-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-fabric-1.20.1-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-fabric-1.21.1-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-fabric-1.21.11-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-fabric-26.1.2-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-fabric-26.2-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-fabric-26.3-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-forge-1.18.2-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-forge-1.19.4-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-forge-1.20.1-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-neoforge-1.21.1-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-neoforge-1.21.11-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-neoforge-26.1.2-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-neoforge-26.2-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-neoforge-26.3-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-paper-1.18-26.3-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-bungeecord-1.18-26.3-1.0.1.jar",
                "DreamDisplays-GDrive-PlayBack-Addon-velocity-1.18-26.3-1.0.1.jar"
        };

        for (String jarName : expectedJars) {
            java.io.File jarFile = new java.io.File(outDir, jarName);
            assertTrue(jarFile.isFile() && jarFile.length() > 10_000, "Missing or empty build: " + jarName);
            try (java.util.jar.JarFile jf = new java.util.jar.JarFile(jarFile)) {
                assertNotNull(jf.getEntry("LICENSE"), "LICENSE missing in " + jarName);
                java.util.Enumeration<java.util.jar.JarEntry> entries = jf.entries();
                while (entries.hasMoreElements()) {
                    String name = entries.nextElement().getName();
                    if (name.endsWith(".class")) {
                        assertTrue(name.startsWith("com/dreamdisplays/addon/gdrive/"),
                                "Unexpected class packaged in " + jarName + ": " + name);
                    }
                }
                if (jarName.contains("-fabric-")) {
                    assertNotNull(jf.getEntry("fabric.mod.json"), "fabric.mod.json missing in " + jarName);
                    assertNotNull(jf.getEntry("dreamdisplays_gdrive.mixins.json"), "mixins json missing in " + jarName);
                } else if (jarName.contains("-forge-")) {
                    assertNotNull(jf.getEntry("META-INF/mods.toml"), "mods.toml missing in " + jarName);
                    assertNotNull(jf.getEntry("pack.mcmeta"), "pack.mcmeta missing in " + jarName);
                    assertEquals("dreamdisplays_gdrive.mixins.json",
                            jf.getManifest().getMainAttributes().getValue("MixinConfigs"),
                            "MixinConfigs manifest attribute missing in " + jarName);
                } else if (jarName.contains("-neoforge-")) {
                    assertNotNull(jf.getEntry("META-INF/neoforge.mods.toml"), "neoforge.mods.toml missing in " + jarName);
                    assertNotNull(jf.getEntry("dreamdisplays_gdrive.mixins.json"), "mixins json missing in " + jarName);
                } else if (jarName.contains("-paper-")) {
                    assertNotNull(jf.getEntry("plugin.yml"), "plugin.yml missing in " + jarName);
                    assertNotNull(jf.getEntry("paper-plugin.yml"), "paper-plugin.yml missing in " + jarName);
                } else if (jarName.contains("-bungeecord-")) {
                    assertNotNull(jf.getEntry("bungee.yml"), "bungee.yml missing in " + jarName);
                } else if (jarName.contains("-velocity-")) {
                    assertNotNull(jf.getEntry("velocity-plugin.json"), "velocity-plugin.json missing in " + jarName);
                }
            }
        }
    }

    @Test
    @DisplayName("Verify tail moov caching in StreamProxy for massive 12.8 GB files")
    void testTailMoovCaching() {
        byte[] syntheticHead = new byte[1024];
        byte[] syntheticTail = new byte[2048];
        long tailOffset = 12_778_431_566L;
        long totalLength = 12_785_488_497L;

        String loopbackUrl = GoogleDriveStreamProxy.getInstance().registerStream(
                "test12gb",
                "http://example.com/video.mp4",
                "http://example.com/fallback.mp4",
                totalLength,
                "video/mp4",
                syntheticHead,
                syntheticTail,
                tailOffset
        );

        assertNotNull(loopbackUrl);
        assertTrue(loopbackUrl.contains("/gdrive/stream?token="));

        // Test fetching block overlapping tail offset
        GoogleDriveStreamProxy.StreamEntry entry = new GoogleDriveStreamProxy.StreamEntry(
                "test12gb",
                "http://example.com/video.mp4",
                "http://example.com/fallback.mp4",
                totalLength,
                "video/mp4",
                syntheticHead,
                syntheticTail,
                tailOffset
        );

        GoogleDriveStreamProxy.Chunk chunk = GoogleDriveStreamProxy.getInstance().cachedFetch(entry, tailOffset, tailOffset + 100);
        assertEquals(206, chunk.status());
        assertEquals(101, chunk.bytes().length);
    }

    private static byte[] wrapBox(String type, byte[] payload) {
        int size = payload.length + 8;
        ByteBuffer buf = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN);
        buf.putInt(size);
        buf.put(type.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        buf.put(payload);
        return buf.array();
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] res = new byte[a.length + b.length];
        System.arraycopy(a, 0, res, 0, a.length);
        System.arraycopy(b, 0, res, a.length, b.length);
        return res;
    }
}
