package com.dreamdisplays.addon.gdrive;

import com.dreamdisplays.api.media.source.MediaMetadata;
import com.dreamdisplays.api.media.source.ResolvedMedia;
import com.dreamdisplays.api.media.stream.MediaStream;
import com.dreamdisplays.media.source.youtube.YtDlp;
import com.dreamdisplays.media.source.youtube.model.YtStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Isolated Tier 3 yt-dlp fallback helper.
 * Kept in a separate class so GoogleDriveApiClient has no direct bytecode reference
 * to client-only DreamDisplays YouTube extractor classes on server-only platforms (e.g. Paper).
 */
final class GoogleDriveYtDlpFallback {

    private static final Logger LOGGER = LoggerFactory.getLogger(GoogleDriveYtDlpFallback.class);

    private GoogleDriveYtDlpFallback() {}

    static ResolvedMedia resolve(String fileId) {
        String canonicalUrl = GoogleDriveUrlHelper.toCanonicalViewUrl(fileId);
        try {
            List<YtStream> ytStreams = YtDlp.INSTANCE.fetch(canonicalUrl);
            if (ytStreams == null || ytStreams.isEmpty()) {
                return null;
            }

            List<MediaStream> streams = new ArrayList<>();
            String fallback = GoogleDriveUrlHelper.toDirectDownloadUrl(fileId);
            for (YtStream ys : ytStreams) {
                MediaStream base = ys.toMediaStream();
                String proxied = GoogleDriveStreamProxy.getInstance().registerStream(
                        fileId,
                        base.getUrl(),
                        fallback,
                        0,
                        "video/mp4",
                        null
                );
                streams.add(new MediaStream(
                        proxied,
                        base.getType(),
                        base.getCodec(),
                        base.getWidth(),
                        base.getHeight(),
                        base.getFps(),
                        base.getBitrate(),
                        base.getAudioTrackName(),
                        base.getAudioTrackLang(),
                        base.isDefault(),
                        base.getSeekByDecoding()
                ));
            }

            YtStream first = ytStreams.get(0);
            long durNanos = 0L;
            for (YtStream ys : ytStreams) {
                if (ys.getDurationNanos() > 0L) {
                    durNanos = ys.getDurationNanos();
                    break;
                }
            }

            MediaMetadata metadata = new MediaMetadata(
                    first.getTitle() != null ? first.getTitle() : "Google Drive Video",
                    "Google Drive",
                    durNanos > 0 ? (durNanos / 1_000_000L) : null,
                    first.getThumbnailUrl(),
                    first.getViewCount(),
                    null,
                    null
            );

            return new ResolvedMedia(
                    streams,
                    metadata,
                    false,
                    true,
                    Collections.emptyList()
            );
        } catch (Throwable t) {
            LOGGER.debug("[GDrive Addon] YtDlp fallback failed: {}", t.getMessage());
            return null;
        }
    }
}
