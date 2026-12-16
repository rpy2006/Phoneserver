# Stage 2: Network Diagnostics and Connection Monitor

## Navigation

- [Advanced Networking index](README.md)
- [Stage 1 report](stage1-network-overview-remote-access.md)
- [Architecture audit](architecture-audit.md)
- [Remote access API](../api/remote-api.md)

**Status: implemented and build-tested.** Stage 2 adds real, bounded network
checks and a live view of PhoneServer-owned connections. It does not add a
system-wide monitor, a second server, SQL, Compose or a new dependency.

## What was implemented

### Connection lifecycle and measured traffic

`SimpleHttpServer` now records a process-local `ConnectionRecord` for every
accepted client on both the HTTP and HTTPS listeners:

- `network/http/ConnectionRecord.java` — immutable id, IP and start time plus
  mutable method, sanitized path, bytes read/written, status, blocked flag,
  state and close reason. No headers, bodies, credentials, tokens or sockets
  are retained.
- `network/http/ConnectionMonitor.java` — thread-safe active map plus a bounded
  deque of the most recent 200 completed connections.
- The socket input stream is wrapped by a counting stream, so `bytesIn` is the
  number of bytes actually read from the client; the existing output counter
  gives real `bytesOut`. The request label is sanitized before it is stored:
  query strings and unsafe characters are removed.
- Load-shed rejections and client-thread failures are also recorded as closed
  connections with explicit reasons.
- `ServerService.startServer()` resets process-local connection records when
  the HTTP listener starts.

`ServerService.getActiveHandlerCount()` exposes the real number of in-use
client handler slots across the HTTP and HTTPS listeners. It is distinct from
`ServerStats.getActiveClientCount()`, which counts unique client IPs seen in the
last five minutes; the UI labels both separately.

`data/network/ConnectionHistoryStore.java` stores only aggregate snapshots in
app-private encrypted JSON at `files/network/connection-history.json`. It is
bounded to 120 entries and uses the existing `JsonStorage` atomic writer.
Per-connection details remain process-local and are never persisted.

### Network diagnostics

`network/diagnostics/NetworkDiagnostics.java` provides five real checks:

| Check | What it does | Honest limitation |
|---|---|---|
| `dns` | Resolves a hostname with `InetAddress.getAllByName` under a bounded wait. | Hostnames are resolved but never used as port/HTTP targets. |
| `ping` | Best-effort `InetAddress.isReachable` against an allowed IP literal. | Android does not guarantee ICMP replies for unprivileged apps; failure is reported as such. |
| `port` | TCP connect with a 2 second timeout to an allowed IP literal and port. | No banner grabbing or service identification. |
| `http` | GET to an allowed IP-literal origin with a 2 second timeout, no redirects and at most 8 KiB read. | Certificate validation is unchanged; self-signed certs fail visibly. No response body is kept. |
| `connectivity` | Reads the active Android `ConnectivityManager` network and transport. | Reports the active network, not proof of internet reachability. |

All checks run off the UI thread. Each result records a real millisecond
duration, status (`pass`, `fail`, `error`), detail or error, and check time.
`NetworkApi.runDiagnostics(...)` runs the standard five-check set in a stable
order or one named check. Unknown types fail explicitly.

Target restrictions are enforced before any socket is opened:

- `port`, `ping` and `http` accept only IP literals classified as loopback or
  private;
- public and link-local literals, hostnames, credentials, query strings and
  fragments are rejected for connection checks;
- the port must be between 1 and 65535;
- HTTP accepts only `http`/`https`, never follows redirects, and never bypasses
  TLS validation.

This prevents the feature from becoming an open proxy or SSRF primitive while
still allowing useful local and LAN checks.

### Protected API additions

`network/http/NetworkApi.java` now dispatches the whole authenticated
`/api/v1/network/*` surface. `DataApi` routes `network` to it; the Stage 1
overview response is unchanged.

| Method | Path | Authorization | Purpose |
|---|---|---|---|
| `GET` | `/api/v1/network/overview` | Admin or `system.read` | Existing Stage 1 listener/address summary. |
| `GET` | `/api/v1/network/connections` | Admin or `system.read` | Active and recent PhoneServer connection records plus measured request counters. |
| `GET` | `/api/v1/network/history?limit=N` | Admin or `system.read` | Most recent bounded aggregate snapshots (`1..120`, default `60`). |
| `POST` | `/api/v1/network/diagnostics` | Administrator credential only | Runs bounded checks. |

Diagnostic execution requires the interactive administrator credential rather
than a read-only token. All routes inherit the existing rate limit, quota,
concurrency, CORS, JSON error and access-log behaviour of `DataApi`. There is
still no public status route and no `/admin` route.

Request body for diagnostics:

```json
{
  "type": "all",
  "target": "127.0.0.1",
  "port": 8080,
  "httpUrl": "http://127.0.0.1:8080/status"
}
```

`type` may be `all`, `dns`, `ping`, `port`, `http` or `connectivity`. Omitted
values use the loopback defaults shown above.

### In-app screens

- `ui/network/NetworkDiagnosticsActivity.java` and
  `res/layout/activity_network_diagnostics.xml`
  — editable target, port and URL; Run checks action; per-check result cards
  with status, measured duration and actual detail/error; summary counts.
- `ui/network/ConnectionMonitorActivity.java` and
  `res/layout/activity_connection_monitor.xml`
  — refreshes every five seconds only while resumed, plus manual refresh;
  shows live connection records, recent completed connections, measured
  request traffic and bounded aggregate history.
- `res/layout/item_network_diagnostic.xml` and
  `res/layout/item_network_connection.xml` — shared home-themed result rows.
- Both activities are registered in `AndroidManifest.xml` with
  `Theme.PhoneServer.Home` and `exported="false"`, and are opened from two new
  rows in the Advanced Networking hub.

The monitor explicitly says that its counters cover PhoneServer listeners and
completed requests only, not device-wide network traffic.

## Security decisions

- No credentials, bearer tokens, pairing codes, private keys, headers or
  request/response bodies appear in connection records, diagnostics, history or
  UI text.
- Paths are stripped of query strings and sanitized before display or storage.
- Diagnostic targets are restricted before socket creation; public targets and
  hostnames cannot be used for port or HTTP checks.
- TLS certificate validation is never bypassed; a self-signed certificate is
  reported as an error rather than silently accepted.
- Connection history is bounded in memory (200 records) and on disk (120
  aggregate snapshots), so request volume cannot grow storage without bound.
- Diagnostics are administrator-only over the API; read-only tokens can view
  connection state but cannot trigger probes.
- No Android VPN consent, background execution or network restriction is
  bypassed. No port forwarding, DDNS registration or automatic public exposure
  is performed.
- The UI distinguishes in-flight handler slots from recent unique client IPs,
  avoiding a false "active connections" claim.
- No new dependency, SQL database, Compose UI, service or HTTP listener was
  added.

## Files changed

Modified:

- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/DataApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/NetworkOverviewApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/SimpleHttpServer.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/service/ServerService.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/AdvancedNetworkingActivity.java`
- `app/src/main/res/layout/activity_advanced_networking.xml`
- `docs/advanced-networking/README.md`

Added:

- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/ConnectionHistoryStore.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/package-info.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/diagnostics/NetworkDiagnostic.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/diagnostics/NetworkDiagnostics.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/diagnostics/package-info.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/ConnectionMonitor.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/ConnectionRecord.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/NetworkApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/ConnectionMonitorActivity.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/NetworkDiagnosticsActivity.java`
- `app/src/main/res/layout/activity_connection_monitor.xml`
- `app/src/main/res/layout/activity_network_diagnostics.xml`
- `app/src/main/res/layout/item_network_connection.xml`
- `app/src/main/res/layout/item_network_diagnostic.xml`
- `app/src/test/java/com/yadaventerprise/phoneserver/network/diagnostics/NetworkDiagnosticsTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/network/http/ConnectionMonitorTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/network/http/NetworkApiAuthTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/ui/network/ConnectionMonitorActivityTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/ui/network/NetworkDiagnosticsActivityTest.java`
- `docs/advanced-networking/stage2-diagnostics-connection-monitor.md`

Stage 1 files remain uncommitted alongside these Stage 2 changes. No existing
stored credential, user-data format or protected file was changed.

## Verification

Command:

```sh
ANDROID_HOME=/tmp/android-sdk ANDROID_SDK_ROOT=/tmp/android-sdk \
  bash ./gradlew compileDebugJavaWithJavac testDebugUnitTest assembleDebug lintDebug --console=plain
```

Observed:

- `compileDebugJavaWithJavac`: passed.
- `testDebugUnitTest`: passed — **444 tests, 0 failures, 0 errors, 192 skipped**.
  The suite was 430 tests / 190 skipped after Stage 1. Fourteen tests were
  added; two API authorization tests are skipped on this aarch64 host by the
  existing `DataTestSupport.assumeRobolectricRuntimeSupported()` guard.
- `assembleDebug`: passed; `app/build/outputs/apk/debug/app-debug.apk` produced.
- `lintDebug`: failed with **16 pre-existing errors and 2184 warnings**. No
  error is in any Stage 2 file. New warnings are the same kinds already present
  in the app's home-themed screens (hardcoded UI text, `SetTextI18n`,
  `ContentDescription`, `Autofill`, root `Overdraw`); they were not introduced
  as errors or fixed as part of this stage.

`gradle.properties` still has the protected hash
`d12caea50c567c9101c88fd75e1e479e902a48e5d09a8adf4583c4cb5f327178`.
`git diff --check` passed. No commit or push has been made.

## Limitations

- Ping is best-effort on Android; a failed ICMP reply is not proof that a host
  is offline.
- DNS lookups are bounded by a worker wait, but the underlying resolver call
  cannot always be interrupted instantly.
- Connection details are process-local. They disappear on process death and
  are reset when the HTTP listener starts; only aggregate snapshots persist.
- Aggregate history is written on each monitor/API refresh, not on every
  request, by design.
- `bytesIn` counts bytes read from the socket, including headers and the body;
  `bytesOut` counts bytes written. `ServerStats.bytesUp/bytesDown` are the
  pre-existing request-body/response-body counters and use different semantics.
- The diagnostic API executes checks synchronously inside an authenticated
  request handler with a worst case of roughly eight seconds for `type=all`.
  The in-app runner performs the same checks on its own background thread.
- Dynamic DNS, reverse proxy, tunnels, bandwidth control, IP rules, new QR
  pairing and network profiles remain unimplemented.
- Manual on-device verification is still pending: confirm the hub rows open,
  checks produce real timings, LAN targets work, public targets are rejected,
  and the monitor stops polling when the screen is paused.

## Next stage

Stage 3 will add IP allow/block rules and a secure device-pairing flow, with
server-side enforcement before protected requests and tests for lockout
safety.
