package com.dreamdisplays.addon.gdrive;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * High-performance URL parsing and canonicalization utility for Google Drive links.
 * Handles share URLs, preview links, download endpoints, usercontent redirects, and legacy formats.
 */
public final class GoogleDriveUrlHelper {

    private static final Pattern PATH_ID_PATTERN = Pattern.compile(
            "/(?:file/d|d|open)/([a-zA-Z0-9_-]{10,})"
    );

    private static final Pattern QUERY_ID_PATTERN = Pattern.compile(
            "[?&](?:id|docid)=([a-zA-Z0-9_-]{10,})"
    );

    private static final Pattern CONFIRM_TOKEN_PATTERN = Pattern.compile(
            "[?&]confirm=([a-zA-Z0-9_-]+)"
    );

    private static final Pattern UUID_PATTERN = Pattern.compile(
            "[?&]uuid=([a-zA-Z0-9_-]+)"
    );

    private static final Pattern WORKSPACE_VIDEO_KEY_PATTERN = Pattern.compile(
            "\"([A-Za-z0-9_-]{30,50})\"\\s*,\\s*\"https://workspacevideo-pa\\.googleapis\\.com\""
    );

    private static final Pattern CLIENTS6_KEY_PATTERN = Pattern.compile(
            "\"https://clients6\\.google\\.com\"\\s*,\\s*null\\s*,\\s*\"([A-Za-z0-9_-]{30,50})\""
    );

    private GoogleDriveUrlHelper() {}

    /**
     * Determines whether the given URL points to a Google Drive resource.
     */
    public static boolean isGoogleDriveUrl(String url) {
        if (url == null || url.isBlank()) {
            return false;
        }

        String trimmed = url.trim();
        String host = extractHost(trimmed);
        if (host != null) {
            if (host.equals("drive.google.com") || host.endsWith(".drive.google.com")
                    || host.equals("docs.google.com") || host.endsWith(".docs.google.com")
                    || host.equals("drive.usercontent.google.com") || host.endsWith(".drive.usercontent.google.com")) {
                return true;
            }
        }

        // Check if raw URL contains drive identifiers
        return trimmed.contains("drive.google.com")
                || trimmed.contains("docs.google.com")
                || trimmed.contains("drive.usercontent.google.com");
    }

    /**
     * Extracts the canonical Google Drive File ID from any variant of a Google Drive URL.
     */
    public static String extractFileId(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }

        String decoded = url.trim();
        try {
            decoded = URLDecoder.decode(decoded, StandardCharsets.UTF_8);
        } catch (Exception ignored) {}

        // 1. Match path: /file/d/{id}/view, /d/{id}, /open/{id}
        Matcher pathMatcher = PATH_ID_PATTERN.matcher(decoded);
        if (pathMatcher.find()) {
            return pathMatcher.group(1);
        }

        // 2. Match query parameter: ?id={id} or &id={id} or ?docid={id}
        Matcher queryMatcher = QUERY_ID_PATTERN.matcher(decoded);
        if (queryMatcher.find()) {
            return queryMatcher.group(1);
        }

        // 3. Fallback: URI path inspection
        try {
            URI uri = URI.create(url.trim());
            String path = uri.getPath();
            if (path != null) {
                String[] segments = path.split("/");
                for (int i = 0; i < segments.length; i++) {
                    if (("d".equals(segments[i]) || "file".equals(segments[i])) && i + 1 < segments.length) {
                        String candidate = segments[i + 1];
                        if ("d".equals(candidate) && i + 2 < segments.length) {
                            candidate = segments[i + 2];
                        }
                        if (candidate.length() >= 10 && candidate.matches("[a-zA-Z0-9_-]+")) {
                            return candidate;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}

        return null;
    }

    /**
     * Constructs the canonical web view URL for the file ID.
     */
    public static String toCanonicalViewUrl(String fileId) {
        return "https://drive.google.com/file/d/" + fileId + "/view";
    }

    /**
     * Constructs the web preview URL for the file ID.
     */
    public static String toPreviewUrl(String fileId) {
        return "https://drive.google.com/file/d/" + fileId + "/preview";
    }

    /**
     * Constructs the primary direct download endpoint URL for virus scan confirmation negotiation.
     */
    public static String toDirectDownloadUrl(String fileId) {
        return "https://drive.google.com/uc?id=" + fileId + "&export=download";
    }

    /**
     * Constructs the authorized direct download URL with session confirmation and dynamic UUID.
     */
    public static String toAuthorizedDownloadUrl(String fileId, String confirm, String uuid) {
        StringBuilder sb = new StringBuilder("https://drive.usercontent.google.com/download?id=");
        sb.append(fileId).append("&export=download");
        if (confirm != null && !confirm.isBlank()) {
            sb.append("&confirm=").append(confirm);
        } else {
            sb.append("&confirm=t");
        }
        if (uuid != null && !uuid.isBlank()) {
            sb.append("&uuid=").append(uuid);
        }
        return sb.toString();
    }

    /**
     * Extracts the runtime Google Workspace Video Playback public key embedded in Google Drive's
     * /preview or /view HTML page configuration, avoiding any hardcoded API keys in source code.
     */
    public static String extractPlaybackApiKey(String html) {
        if (html == null || html.isBlank()) {
            return null;
        }
        Matcher m = WORKSPACE_VIDEO_KEY_PATTERN.matcher(html);
        if (m.find()) {
            return m.group(1);
        }
        Matcher fallback = CLIENTS6_KEY_PATTERN.matcher(html);
        if (fallback.find()) {
            return fallback.group(1);
        }
        return null;
    }

    /**
     * Constructs the Google Workspace Video Playback API URL for metadata & progressive streams
     * using a runtime-extracted (or user-configured) key.
     */
    public static String toApiPlaybackUrl(String fileId, String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("Missing Google Drive playback API key.");
        }
        return "https://content-workspacevideo-pa.googleapis.com/v1/drive/media/"
                + fileId + "/playback?key=" + apiKey.trim();
    }

    private static String extractHost(String url) {
        try {
            int schemeIdx = url.indexOf("://");
            String withoutScheme = schemeIdx >= 0 ? url.substring(schemeIdx + 3) : url;
            int slashIdx = withoutScheme.indexOf('/');
            String hostAndPort = slashIdx >= 0 ? withoutScheme.substring(0, slashIdx) : withoutScheme;
            int colonIdx = hostAndPort.indexOf(':');
            String host = colonIdx >= 0 ? hostAndPort.substring(0, colonIdx) : hostAndPort;
            return host.toLowerCase(Locale.ROOT).trim();
        } catch (Exception e) {
            return null;
        }
    }
}
