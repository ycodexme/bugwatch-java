package com.roomylabs.bugwatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;

/** Minimal test runner for environments without JUnit on classpath. */
public class BugwatchTest {
    static int passed = 0, failed = 0;

    public static void main(String[] args) throws Exception {
        BugwatchTest t = new BugwatchTest();
        List<Runnable> tests = List.of(
            t::parsesValidDsn, t::rejectsHttpByDefault, t::allowsHttpOptin,
            t::rejectsMissingKey, t::rejectsMissingProject,
            t::stripsPiiFromUser, t::stripsSensitiveHeaders,
            t::payloadShape, t::exceptionPayloadFromRealException, t::jsonEscaping
        );
        for (Runnable r : tests) {
            try { r.run(); passed++; }
            catch (AssertionError | Exception e) { failed++; System.err.println("FAIL: " + e.getMessage()); }
        }
        System.out.println(passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    @BeforeEach
    void reset() {
        // each test re-inits with its own DSN
    }

    void parsesValidDsn() {
        BugwatchDsn d = BugwatchDsn.parse("https://bw-abc123@bugwatch-api.querymindx.tech/api/22", false);
        assertEquals("bw-abc123", d.publicKey());
        assertEquals("https://bugwatch-api.querymindx.tech", d.baseUrl());
        assertEquals("22", d.projectId());
        assertEquals("https://bugwatch-api.querymindx.tech/api/22/store/", d.storeUrl());
    }

    void rejectsHttpByDefault() {
        assertThrows(IllegalArgumentException.class, () -> BugwatchDsn.parse("http://k@h/api/1", false));
    }

    void allowsHttpOptin() {
        BugwatchDsn d = BugwatchDsn.parse("http://k@localhost:8011/api/1", true);
        assertEquals("http://localhost:8011", d.baseUrl());
    }

    void rejectsMissingKey() {
        assertThrows(IllegalArgumentException.class, () -> BugwatchDsn.parse("https://h/api/1", false));
    }

    void rejectsMissingProject() {
        assertThrows(IllegalArgumentException.class, () -> BugwatchDsn.parse("https://k@h", false));
    }

    void stripsPiiFromUser() {
        Map<String, Object> clean = BugwatchScope.stripPiiUser(new LinkedHashMap<>(Map.of(
            "id", 1, "email", "a@b.c", "name", "Bob", "ip_address", "1.2.3.4")));
        assertEquals(Map.of("id", 1, "name", "Bob"), clean);
    }

    void stripsSensitiveHeaders() {
        Map<String, Object> clean = BugwatchScope.stripPiiRequest(new LinkedHashMap<>(Map.of(
            "method", "GET",
            "headers", new LinkedHashMap<>(Map.of("Cookie", "x", "Authorization", "Bearer t", "Accept", "*/*")))));
        assertEquals(Map.of("Accept", "*/*"), clean.get("headers"));
        assertEquals("GET", clean.get("method"));
    }

    void payloadShape() {
        Bugwatch.init("https://k@testhost/api/9", "test", "1.2.3", false, false, false);
        Bugwatch.setTag("env", "ci");
        Bugwatch.setUser(new LinkedHashMap<>(Map.of("id", 7, "email", "x@y.z")));
        Bugwatch.addBreadcrumb("clicked", "ui", "info", null);
        Map<String, Object> exception = new LinkedHashMap<>();
        exception.put("type", "RuntimeException");
        exception.put("value", "boom");
        exception.put("stacktrace", Map.of("frames", List.of()));
        Map<String, Object> p = Bugwatch.buildPayload("e".repeat(32), "error", "boom", "App.java:10", exception, null, null);
        assertEquals("e".repeat(32), p.get("event_id"));
        assertEquals("error", p.get("level"));
        assertEquals("boom", p.get("message"));
        assertEquals("test", p.get("environment"));
        assertEquals("1.2.3", p.get("release"));
        assertEquals("java", p.get("platform"));
        assertEquals("RuntimeException", ((Map<?, ?>) p.get("exception")).get("type"));
        assertEquals(Map.of("env", "ci"), p.get("tags"));
        assertEquals(Map.of("id", 7), p.get("user")); // email stripped
        assertEquals(1, ((List<?>) p.get("breadcrumbs")).size());
    }

    void exceptionPayloadFromRealException() {
        try { throw new IllegalArgumentException("bad input"); }
        catch (IllegalArgumentException e) {
            Bugwatch.init("https://k@testhost/api/9", "test", null, false, false, false);
            String eventId = Bugwatch.captureException(e);
            assertNotNull(eventId);
            assertEquals(32, eventId.length());
        }
    }

    void jsonEscaping() {
        String out = Json.write(Map.of("msg", "line1\nline2 \"quoted\" back\\slash"));
        assertTrue(out.contains("line1\\nline2"));
        assertTrue(out.contains("\\\"quoted\\\""));
        assertTrue(out.contains("back\\\\slash"));
    }
}
