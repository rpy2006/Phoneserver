# Stage 5 - Dynamic DNS and Reverse Proxy

## Scope

This stage adds dynamic DNS updates and a tightly constrained, host-based reverse proxy. It reuses the single existing HTTP/HTTPS server (`SimpleHttpServer`), the existing encrypted JSON storage helper (`JsonStorage`), and the existing access-password authorization path. No admin website, second server, SQL, Compose or new dependency is introduced.

Two read-only status endpoints were added to the existing authenticated network API: `GET /api/v1/network/ddns` (credential-masked status) and `GET /api/v1/network/proxy` (enable state and rules). Both require admin or `system.read`; there is no unauthenticated route and no admin website.

## Dynamic DNS

**Files**
- `data/network/NetworkSecretStore.java` — Android Keystore (AES/GCM) encryption for credentials. Values are stored as `ks1:`-prefixed ciphertext; plaintext credentials are never written to JSON or logged.
- `data/network/ddns/DdnsConfig.java` — provider id, hostname, credentials, custom HTTPS update URL, interval, and last-known IP/status/error/timestamps. `toSafeJson()` masks credentials.
- `data/network/ddns/DdnsProvider.java` + `DdnsProviderRegistry.java` — provider interface with DuckDNS, No-IP and a custom HTTPS-URL provider.
- `data/network/ddns/DdnsStore.java` — `files/network/ddns.json`, encrypted atomic JSON, app-private; encrypts password/token before persisting and decrypts on read.
- `data/network/ddns/PublicIpResolver.java` — resolves the public IP from a small set of HTTPS echo services; rejects non-IP and private/loopback responses, bounded read/timeout, no redirects, TLS validation intact.
- `data/network/ddns/DdnsUpdater.java` — resolves the public IP, skips the update when it is unchanged (unless forced), calls the provider over HTTPS, and records real status/errors/last-success timestamps.
- `data/network/ddns/DdnsScheduler.java` + `DdnsReceiver.java` — `AlarmManager` periodic updates, scheduled from `ServerService`, `BootReceiver` and the settings UI; all work is off the main thread.
- `ui/network/DdnsActivity.java` + `res/layout/activity_ddns.xml` — configuration, status and manual "Run now".

**Security decisions**
- HTTPS-only update endpoints; redirects are not followed and certificates are validated normally.
- Credentials are Keystore-encrypted at rest and never included in API responses or logs. Exception messages (which may contain tokens in URLs) are replaced with a generic error class name.
- Hostnames are strictly validated; custom update URLs must be HTTPS with a host and no embedded userinfo.
- Public IP detection is informational only: a hostname being updated does **not** prove the PhoneServer listener is publicly reachable. No port forwarding or NAT traversal is attempted.

## Reverse Proxy

**Files**
- `data/network/proxy/ProxyRule.java` — public hostname → fixed upstream. Upstream must be a literal loopback/private IP; public IPs and hostnames are rejected. Optional path prefix and per-rule HTTPS/auth requirements. Host matching ignores case, port and trailing dot.
- `data/network/proxy/ProxyRuleStore.java` — `files/network/proxy-rules.json`, encrypted atomic JSON; globally disabled by default; invalid rules are dropped on load/save.
- `network/http/ReverseProxyClient.java` — bounded forwarding with a 6s timeout and 1 MiB response cap, method allowlist, no redirects, default TLS validation, sanitized content type, and no relaying of client credentials or hop-by-hop headers.
- `SimpleHttpServer.java` — `handleReverseProxy()` runs early in `route()` and only handles requests whose `Host` matches an enabled rule; unmatched hosts continue to the existing local routes. Upstream bodies use the existing bandwidth limiter via the response writer.
- `ui/network/ReverseProxyActivity.java` + `res/layout/activity_reverse_proxy.xml` — enable switch, rule list/removal and add-rule form. Linked from the Advanced Networking hub.

**Security decisions**
- Reverse proxy only: the destination is fixed by configuration. There is no caller-supplied URL, so this cannot be used as an open proxy.
- Upstreams are restricted to literal loopback/private IPs to prevent DNS rebinding and SSRF to public services.
- Proxying to this server's own HTTP or HTTPS listener port on loopback is refused to prevent self-forwarding loops (Stage 7 fixed the HTTPS-port case).
- Each rule can require the existing access password; when required, unauthenticated requests are rejected with the existing unauthorized response.
- Request targets are restricted to a single encoded path+query component (no absolute form, backslashes or control characters); path prefixes are checked before forwarding.
- Upstream errors never echo the upstream URL or exception text to clients or logs. Self-signed upstream certificates are not trusted (no trust-all manager).

## Tests

- `DdnsConfigTest`: validation, hostname rules, interval bounds, credential masking, DuckDNS HTTPS URL construction.
- `ProxyRuleTest`: private/loopback acceptance, public/hostname rejection, port/path validation, host and path matching.
- `ReverseProxyClientTest`: self-loop refusal, absolute-form target refusal, method allowlist, public upstream refusal.

## Limitations

- DDNS depends on third-party HTTPS echo services for public IP detection and on the selected provider being reachable from this device.
- The reverse proxy forwards only status, content type and body; it does not relay arbitrary upstream headers, WebSockets or streaming responses.
- Rules target IP literals only; a service referred to by a changing DNS name must be reconfigured with its current address.
- Proxied traffic is limited by PhoneServer's process-local bandwidth limiter, not by OS-level QoS.
- No Tailscale/WireGuard integration is included in this stage (planned next).

## Verification

Observed on this working tree (Android SDK at `/tmp/android-sdk`):

- `git diff --check` — passed.
- `compileDebugJavaWithJavac testDebugUnitTest assembleDebug` — **BUILD SUCCESSFUL**. 469 tests total, 0 failures/errors, 192 pre-existing Robolectric tests skipped in this environment (277 executed). Stage 5 targeted suites: `DdnsConfigTest`, `ProxyRuleTest`, `ReverseProxyClientTest` — all passed.
- `lintDebug` — **FAILED on the pre-existing repository baseline only**: 16 errors, 2297 warnings. First error is unrelated `SystemNotifier.java:117 MissingPermission`. No Stage 5 file appears in any lint error; Stage 5 contributes warnings only (hardcoded UI text, `Switch` vs `SwitchCompat`, autofill hints, content descriptions) consistent with the existing codebase.

Manual on-device verification is still pending: real DDNS provider updates, real public-IP detection on a device, and proxying to a local service with a configured host rule.
