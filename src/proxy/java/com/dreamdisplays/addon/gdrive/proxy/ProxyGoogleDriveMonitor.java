package com.dreamdisplays.addon.gdrive.proxy;

import com.dreamdisplays.addon.gdrive.GoogleDriveUrlHelper;
import com.dreamdisplays.addon.gdrive.MediaContainerProbe;
import com.dreamdisplays.core.protocol.proxy.ProxyPacketRegistry;
import com.dreamdisplays.core.protocol.proxy.packets.DisplayTokenResolved;
import com.dreamdisplays.core.protocol.proxy.packets.ProxyPacket;
import com.dreamdisplays.core.protocol.proxy.packets.StartNetworkFullscreen;
import com.dreamdisplays.core.protocol.proxy.packets.StartNetworkWatchParty;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Pure-JDK proxy network monitor for Google Drive media URLs coordinated across
 * BungeeCord / Waterfall and Velocity networks by DreamDisplaysProxy.
 *
 * Uses zero SLF4J dependencies so it runs cleanly on BungeeCord (which uses java.util.logging)
 * as well as Velocity (which uses SLF4J).
 */
public final class ProxyGoogleDriveMonitor {

    public static final String PROXY_CHANNEL = "dreamdisplays:proxy";

    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.ALWAYS)
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    private final Consumer<String> infoLogger;
    private final Consumer<String> warnLogger;
    private final ExecutorService worker;

    public ProxyGoogleDriveMonitor(Consumer<String> infoLogger, Consumer<String> warnLogger) {
        this.infoLogger = infoLogger;
        this.warnLogger = warnLogger;
        this.worker = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "GDrive-Proxy-Monitor");
            t.setDaemon(true);
            return t;
        });
    }

    /**
     * Non-destructively observes DreamDisplays proxy channel messages to log and pre-validate
     * Google Drive URLs used in cross-server fullscreen sessions, watch parties, and display tokens.
     */
    public void observeProxyMessage(String sourceServer, byte[] data) {
        if (data == null || data.length == 0) {
            return;
        }
        try {
            ProxyPacket packet = ProxyPacketRegistry.INSTANCE.decode(data);
            if (packet == null) {
                return;
            }
            String url = null;
            String kind = null;
            if (packet instanceof StartNetworkFullscreen) {
                url = ((StartNetworkFullscreen) packet).getUrl();
                kind = "NetworkFullscreen";
            } else if (packet instanceof StartNetworkWatchParty) {
                url = ((StartNetworkWatchParty) packet).getUrl();
                kind = "NetworkWatchParty";
            } else if (packet instanceof DisplayTokenResolved) {
                url = ((DisplayTokenResolved) packet).getUrl();
                kind = "DisplayToken";
            }

            if (url != null && GoogleDriveUrlHelper.isGoogleDriveUrl(url)) {
                String fileId = GoogleDriveUrlHelper.extractFileId(url);
                if (fileId != null) {
                    String finalKind = kind;
                    String origin = sourceServer != null ? sourceServer : "unknown";
                    infoLogger.accept("[GDrive Proxy Addon] Observed Google Drive " + finalKind
                            + " from backend '" + origin + "': fileId=" + fileId);
                    inspectAsync(fileId, finalKind, origin);
                }
            }
        } catch (Throwable ignored) {
            // Never interfere with DreamDisplaysProxy packet handling
        }
    }

    private void inspectAsync(String fileId, String kind, String origin) {
        worker.submit(() -> {
            try {
                String downloadUrl = GoogleDriveUrlHelper.toDirectDownloadUrl(fileId);
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(downloadUrl))
                        .timeout(Duration.ofSeconds(8))
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36")
                        .GET()
                        .build();
                HttpResponse<String> resp = HTTP_CLIENT.send(req, HttpResponse.BodyHandlers.ofString());
                String contentType = resp.headers().firstValue("content-type").orElse("");
                if (contentType.contains("text/html")) {
                    String html = resp.body();
                    if (html != null && (html.contains("Quota exceeded")
                            || html.contains("Too many users have viewed or downloaded this file recently"))) {
                        warnLogger.accept("[GDrive Proxy Addon] WARNING: Google Drive download quota exceeded for "
                                + kind + " fileId=" + fileId + " (origin=" + origin
                                + "). Tip: Right-click the file in Google Drive -> 'Make a copy' and use the copy link.");
                        return;
                    }
                }
                MediaContainerProbe.ContainerInfo info = MediaContainerProbe.probe(resp.uri().toString());
                if (info != null && info.durationMs() > 0) {
                    infoLogger.accept("[GDrive Proxy Addon] Verified Google Drive " + kind + " fileId=" + fileId
                            + " (" + info.width() + "x" + info.height() + ", duration=" + info.durationMs()
                            + "ms, format=" + info.format() + ")");
                }
            } catch (Throwable ignored) {
                // Best-effort diagnostics only
            }
        });
    }

    public void shutdown() {
        worker.shutdownNow();
    }
}
