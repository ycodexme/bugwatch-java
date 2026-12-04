package com.roomylabs.bugwatch;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

/**
 * Official Java SDK for Bugwatch error tracking. Zero dependencies (JDK 11+).
 *
 * <pre>
 * Bugwatch.init("https://bw-KEY@bugwatch-api.querymindx.tech/api/22",
 *               "production", "1.0.0");
 * try {
 *     risky();
 * } catch (Exception e) {
 *     Bugwatch.captureException(e);
 * }
 * Bugwatch.flush();
 * </pre>
 */
public final class Bugwatch {
    private static volatile BugwatchDsn dsn;
    private static volatile String environment = "production";
    private static volatile String release;
    private static volatile boolean debug;
    private static volatile boolean sendDefaultPii;
    private static final BugwatchScope scope = new BugwatchScope();
    private static final ExecutorService pool = Executors.newFixedThreadPool(4, r -> {
        Thread t = new Thread(r, "bugwatch-sender");
        t.setDaemon(true);
        return t;
    });
    private static final List<Future<?>> inFlight = new CopyOnWriteArrayList<>();

    private Bugwatch() {}

    /** Initialize the SDK. HTTPS enforced (allowHttp is dev-only). */
    public static void init(String dsnUrl, String env, String rel, boolean debugMode, boolean pii, boolean allowHttp) {
        dsn = BugwatchDsn.parse(dsnUrl, allowHttp);
        environment = env == null ? "production" : env;
        release = rel;
        debug = debugMode;
        sendDefaultPii = pii;
    }

    public static void init(String dsnUrl) {
        init(dsnUrl, "production", null, false, false, false);
    }

    private static BugwatchDsn cfg() {
        BugwatchDsn d = dsn;
        if (d == null) throw new IllegalStateException("Bugwatch.init must be called before use");
        return d;
    }

    /** Report an exception. */
    public static String captureException(Throwable t) {
        return captureException(t, "error", null);
    }

    public static String captureException(Throwable t, String level, Map<String, String> tags) {
        String eventId = newEventId();
        Map<String, Object> exception = new LinkedHashMap<>();
        exception.put("type", t.getClass().getName());
        exception.put("value", String.valueOf(t.getMessage()));
        List<Map<String, Object>> frames = new ArrayList<>();
        StackTraceElement[] st = t.getStackTrace();
        int limit = Math.min(st.length, 50);
        for (int i = 0; i < limit; i++) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("filename", st[i].getFileName());
            f.put("function", st[i].getMethodName());
            f.put("lineno", st[i].getLineNumber());
            frames.add(f);
        }
        Map<String, Object> stacktrace = new LinkedHashMap<>();
        stacktrace.put("frames", frames);
        exception.put("stacktrace", stacktrace);

        String culprit = null;
        if (st.length > 0 && st[0].getFileName() != null) {
            culprit = st[0].getFileName() + ":" + st[0].getLineNumber();
        }
        send(buildPayload(eventId, level == null ? "error" : level,
                t.getClass().getSimpleName() + ": " + t.getMessage(), culprit, exception, null, tags));
        return eventId;
    }

    /** Report a message. level: debug|info|warning|error|fatal */
    public static String captureMessage(String message) {
        return captureMessage(message, "info", null);
    }

    public static String captureMessage(String message, String level, Map<String, String> tags) {
        String eventId = newEventId();
        send(buildPayload(eventId, level == null ? "info" : level, message, null, null, null, tags));
        return eventId;
    }

    public static void setUser(Map<String, Object> user) { scope.setUser(user); }
    public static void setTag(String key, String value) { scope.setTag(key, value); }
    public static void setContext(Map<String, Object> context) { scope.setContext(context); }
    public static void addBreadcrumb(String message) { scope.addBreadcrumb(message, null, "info", null); }
    public static void addBreadcrumb(String message, String category, String level, Map<String, Object> data) {
        scope.addBreadcrumb(message, category, level, data);
    }

    /** Wait for in-flight sends. Returns true when all completed. */
    public static boolean flush(long timeoutMillis) {
        long deadline = System.currentTimeMillis() + Math.max(0, timeoutMillis);
        for (Future<?> f : inFlight) {
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) return false;
            try { f.get(remaining, TimeUnit.MILLISECONDS); } catch (Exception ignored) {}
        }
        inFlight.clear();
        return true;
    }

    public static boolean flush() { return flush(5000); }

    // ---- internals ----

    private static String newEventId() {
        UUID u = UUID.randomUUID();
        return String.format("%016x%016x", u.getMostSignificantBits(), u.getLeastSignificantBits());
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> buildPayload(String eventId, String level, String message,
                                            String culprit, Map<String, Object> exception,
                                            Map<String, Object> user, Map<String, String> tags) {
        Map<String, Object> snap = scope.snapshot();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("event_id", eventId);
        payload.put("timestamp", Instant.now().toString());
        payload.put("level", level);
        payload.put("message", message);
        payload.put("culprit", culprit);
        payload.put("environment", environment);
        payload.put("release", release);
        payload.put("platform", "java");
        if (exception != null) payload.put("exception", exception);
        Object mergedUser = user != null ? user : snap.get("user");
        if (mergedUser != null) payload.put("user", BugwatchScope.stripPiiUser((Map<String, Object>) mergedUser));
        Map<String, String> mergedTags = new LinkedHashMap<>((Map<String, String>) snap.get("tags"));
        if (tags != null) mergedTags.putAll(tags);
        if (!mergedTags.isEmpty()) payload.put("tags", mergedTags);
        Object crumbs = snap.get("breadcrumbs");
        if (crumbs instanceof List && !((List<?>) crumbs).isEmpty()) payload.put("breadcrumbs", crumbs);
        Object req = ((Map<String, Object>) snap.get("context")).get("request");
        if (req != null) {
            payload.put("request", sendDefaultPii ? req
                    : BugwatchScope.stripPiiRequest((Map<String, Object>) req));
        }
        return payload;
    }

    private static void send(Map<String, Object> payload) {
        BugwatchDsn d = cfg();
        Future<?> f = pool.submit(() -> post(d, payload));
        inFlight.add(f);
        // prune completed
        inFlight.removeIf(Future::isDone);
    }

    static String post(BugwatchDsn d, Map<String, Object> payload) {
        HttpURLConnection conn = null;
        try {
            byte[] body = Json.write(payload).getBytes(StandardCharsets.UTF_8);
            conn = (HttpURLConnection) URI.create(d.storeUrl()).toURL().openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("X-Bugwatch-Key", d.publicKey());
            conn.setRequestProperty("User-Agent", "Bugwatch-Java/0.1.0");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body);
            }
            conn.getResponseCode(); // trigger send
            return null;
        } catch (Exception e) {
            if (debug) System.err.println("bugwatch: send failed: " + e.getMessage());
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
