# Bugwatch Java SDK

Official Java SDK for Bugwatch error tracking. Zero dependencies — JDK 11+.

## Install

```xml
<dependency>
  <groupId>com.roomylabs</groupId>
  <artifactId>bugwatch-sdk</artifactId>
  <version>0.1.0</version>
</dependency>
```

## Quick start

```java
import com.roomylabs.bugwatch.Bugwatch;

Bugwatch.init(
    "https://bw-YOUR_KEY@bugwatch-api.querymindx.tech/api/22",
    "production", "1.0.0"
);

try {
    riskyOperation();
} catch (Exception e) {
    Bugwatch.captureException(e);
}

Bugwatch.captureMessage("Payment confirmed", "info", null);

Bugwatch.flush(); // wait for async sends (short-lived scripts)
```

## API

| Method | Description |
|---|---|
| `init(dsn, env, release, debug, pii, allowHttp)` | Initialize (HTTPS enforced; `allowHttp` dev-only) |
| `captureException(Throwable)` | Report an exception (stack trace → frames) |
| `captureMessage(message, level, tags)` | Report a message (`debug info warning error fatal`) |
| `setUser(map)` / `setTag(k, v)` / `setContext(map)` | Global scope |
| `addBreadcrumb(msg[, category, level, data])` | Breadcrumb (capped at 100) |
| `flush([timeoutMillis])` | Wait for in-flight sends |

## Behavior

- Sends are **async** (daemon executor, 4 threads); call `flush()` in short-lived scripts
- **HTTPS enforced** — `http://` DSNs throw unless `allowHttp=true`
- **PII stripped by default** — `email`/`username`/`ip_address` removed from user; `Cookie`/`Authorization` headers removed from request context
- Failures never crash the host app (silent unless `debug=true`)
- DSN format: `https://<public_key>@<host>/api/<project_id>` (project ingest key — Settings → API keys)
