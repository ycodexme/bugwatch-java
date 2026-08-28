package com.roomylabs.bugwatch;

import java.net.URI;
import java.net.URISyntaxException;

/** Parses a Bugwatch DSN: https://<public_key>@<host>/api/<project_id> */
public final class BugwatchDsn {
    private final String publicKey;
    private final String baseUrl;
    private final String projectId;
    private final String storeUrl;

    private BugwatchDsn(String publicKey, String baseUrl, String projectId, String storeUrl) {
        this.publicKey = publicKey;
        this.baseUrl = baseUrl;
        this.projectId = projectId;
        this.storeUrl = storeUrl;
    }

    public String publicKey() { return publicKey; }
    public String baseUrl() { return baseUrl; }
    public String projectId() { return projectId; }
    public String storeUrl() { return storeUrl; }

    public static BugwatchDsn parse(String dsn, boolean allowHttp) {
        if (dsn == null || dsn.trim().isEmpty()) {
            throw new IllegalArgumentException("DSN must be a non-empty string");
        }
        URI uri;
        try {
            uri = new URI(dsn.trim());
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid DSN: " + e.getMessage(), e);
        }
        String scheme = uri.getScheme();
        if (!"https".equals(scheme) && !"http".equals(scheme)) {
            throw new IllegalArgumentException("Invalid DSN scheme: expected https (got: " + scheme + ")");
        }
        if ("http".equals(scheme) && !allowHttp) {
            throw new IllegalArgumentException("HTTP DSN refused. Use https:// (allowHttp is dev-only)");
        }
        String userInfo = uri.getUserInfo();
        if (userInfo == null || userInfo.isEmpty()) {
            throw new IllegalArgumentException("DSN missing public key before '@'");
        }
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            throw new IllegalArgumentException("DSN missing host");
        }
        int port = uri.getPort();
        String base = scheme + "://" + host + (port > 0 ? ":" + port : "");
        String path = uri.getPath() == null ? "" : uri.getPath();
        String[] parts = path.split("/");
        String projectId = null;
        // skip leading empty segment
        java.util.List<String> segs = new java.util.ArrayList<>();
        for (String p : parts) if (!p.isEmpty()) segs.add(p);
        if (segs.size() >= 2 && segs.get(0).equalsIgnoreCase("api")) {
            projectId = segs.get(1);
        } else if (!segs.isEmpty()) {
            projectId = segs.get(0);
        }
        if (projectId == null || projectId.isEmpty()) {
            throw new IllegalArgumentException("DSN missing project_id in path");
        }
        return new BugwatchDsn(userInfo, base, projectId, base + "/api/" + projectId + "/store/");
    }
}
