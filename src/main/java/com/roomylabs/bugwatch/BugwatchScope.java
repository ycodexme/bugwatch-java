package com.roomylabs.bugwatch;

import java.util.*;
import java.util.concurrent.locks.ReentrantLock;

/** Global scope: tags, user, breadcrumbs, context. Thread-safe. */
public final class BugwatchScope {
    private static final Set<String> PII_KEYS = new HashSet<>(Arrays.asList("email", "username", "ip_address", "ip"));
    private static final Set<String> SENSITIVE_HEADERS = new HashSet<>(Arrays.asList("cookie", "authorization", "x-bugwatch-key", "set-cookie"));
    private static final int MAX_BREADCRUMBS = 100;

    private final ReentrantLock lock = new ReentrantLock();
    private final Map<String, String> tags = new LinkedHashMap<>();
    private Map<String, Object> user;
    private final List<Map<String, Object>> breadcrumbs = new ArrayList<>();
    private final Map<String, Object> context = new LinkedHashMap<>();

    public void setUser(Map<String, Object> user) {
        lock.lock();
        try { this.user = stripPiiUser(user); } finally { lock.unlock(); }
    }

    public void setTag(String key, String value) {
        lock.lock();
        try { tags.put(key, value); } finally { lock.unlock(); }
    }

    public void setContext(Map<String, Object> context) {
        lock.lock();
        try { this.context.putAll(context); } finally { lock.unlock(); }
    }

    public void addBreadcrumb(String message, String category, String level, Map<String, Object> data) {
        Map<String, Object> crumb = new LinkedHashMap<>();
        crumb.put("timestamp", java.time.Instant.now().toString());
        crumb.put("message", message);
        crumb.put("level", level == null ? "info" : level);
        if (category != null) crumb.put("category", category);
        if (data != null) crumb.put("data", data);
        lock.lock();
        try {
            breadcrumbs.add(crumb);
            if (breadcrumbs.size() > MAX_BREADCRUMBS) breadcrumbs.remove(0);
        } finally { lock.unlock(); }
    }

    public Map<String, Object> snapshot() {
        lock.lock();
        try {
            Map<String, Object> snap = new LinkedHashMap<>();
            snap.put("tags", new LinkedHashMap<>(tags));
            snap.put("user", user == null ? null : new LinkedHashMap<>(user));
            List<Map<String, Object>> crumbs = new ArrayList<>();
            for (Map<String, Object> b : breadcrumbs) crumbs.add(new LinkedHashMap<>(b));
            snap.put("breadcrumbs", crumbs);
            snap.put("context", new LinkedHashMap<>(context));
            return snap;
        } finally { lock.unlock(); }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> stripPiiUser(Map<String, Object> user) {
        if (user == null) return null;
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : user.entrySet()) {
            if (!PII_KEYS.contains(e.getKey().toLowerCase())) out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> stripPiiRequest(Map<String, Object> req) {
        Map<String, Object> out = new LinkedHashMap<>(req);
        Object headersObj = out.get("headers");
        if (headersObj instanceof Map) {
            Map<String, Object> cleaned = new LinkedHashMap<>();
            for (Object e0 : ((Map<Object, Object>) headersObj).entrySet()) {
                Map.Entry<Object, Object> e = (Map.Entry<Object, Object>) e0;
                if (!SENSITIVE_HEADERS.contains(String.valueOf(e.getKey()).toLowerCase())) {
                    cleaned.put(String.valueOf(e.getKey()), e.getValue());
                }
            }
            out.put("headers", cleaned);
        }
        return out;
    }
}
