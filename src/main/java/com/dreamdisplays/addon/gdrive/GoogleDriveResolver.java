package com.dreamdisplays.addon.gdrive;

import com.dreamdisplays.api.media.source.MediaResolverService;
import com.dreamdisplays.api.media.source.MediaSource;
import com.dreamdisplays.api.media.source.ResolvedMedia;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * High-priority MediaResolverService that resolves Google Drive links into high-quality,
 * multi-resolution, scrubbable streams with accurate duration.
 *
 * Priority is 100 (higher than DirectStreamResolver=20 and NewPipeResolver=10), ensuring Google Drive
 * links are handled cleanly before generic resolvers can mangle or reject them.
 */
public final class GoogleDriveResolver implements MediaResolverService {

    private static final Logger LOGGER = LoggerFactory.getLogger(GoogleDriveResolver.class);
    public static final GoogleDriveResolver INSTANCE = new GoogleDriveResolver();

    private static final long CACHE_TTL_MS = 15 * 60 * 1000L; // 15 minutes

    private record CacheEntry(ResolvedMedia media, long timestamp) {
        boolean isExpired() {
            return System.currentTimeMillis() - timestamp > CACHE_TTL_MS;
        }
    }

    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    private GoogleDriveResolver() {}

    @Override
    public int getPriority() {
        return 100;
    }

    @Override
    public boolean canResolve(MediaSource source) {
        if (source == null) return false;
        String url = source.toResolvableUrl();
        if (url == null || url.isBlank()) {
            url = source.toString();
        }
        return GoogleDriveUrlHelper.isGoogleDriveUrl(url) || GoogleDriveUrlHelper.extractFileId(url) != null;
    }

    @Override
    public ResolvedMedia resolve(MediaSource source) {
        String url = source.toResolvableUrl();
        if (url == null || url.isBlank()) {
            url = source.toString();
        }

        String fileId = GoogleDriveUrlHelper.extractFileId(url);
        if (fileId == null) {
            throw new IllegalArgumentException("Cannot extract Google Drive file ID from source: " + source);
        }

        CacheEntry cached = cache.get(fileId);
        if (cached != null && !cached.isExpired()) {
            LOGGER.debug("[GDrive Addon] Serving cached resolution for fileId={}", fileId);
            return cached.media();
        }

        ResolvedMedia resolved = GoogleDriveApiClient.resolve(fileId, url);
        cache.put(fileId, new CacheEntry(resolved, System.currentTimeMillis()));
        return resolved;
    }

    @Override
    public boolean prefetch(MediaSource source) {
        try {
            resolve(source);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public void invalidate(String urlOrId) {
        if (urlOrId == null) return;
        String id = GoogleDriveUrlHelper.extractFileId(urlOrId);
        if (id != null) {
            cache.remove(id);
        } else {
            cache.remove(urlOrId);
        }
    }
}
