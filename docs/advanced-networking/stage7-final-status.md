# Stage 7 — Final status, API contract and tests

## Navigation

- [Advanced Networking index](README.md)
- [API reference](api-reference.md)
- [Stage 1](stage1-network-overview-remote-access.md) · [Stage 2](stage2-diagnostics-connection-monitor.md) · [Stage 3](stage3-ip-rules-device-pairing.md) · [Stage 4](stage4-profiles-bandwidth.md) · [Stage 5](stage5-ddns-reverse-proxy.md) · [Stage 6](stage6-tailscale-wireguard.md)

## Actual status

| Area | Status | Notes |
|---|---|---|
| Architecture audit + Remote Access | Implemented | Reviewed and reused `RemoteSettingsStore`, `RemoteAccessSettingsActivity`, `HttpsConfigStore`, `ContentStore`, `ServerService`, TLS and `DataApi`; no third source of truth. |
| Network Overview | Implemented | Protected `GET /api/v1/network/overview`; real listener/address/TLS/remote-access state. Public address is the configured HTTPS origin only. |
| Diagnostics | Implemented | Real DNS/ping/connectivity/port/HTTP checks, bounded targets, hard timeouts, measured timings/errors, async UI, admin-only API. |
| Connection Monitor | Implemented | PhoneServer-only process-local records, measured bytes, active handler count and bounded aggregate JSON history. |
| IP Rules | Implemented | Allow/block exact IP and IPv4 CIDR, temporary/permanent, evaluated in the single HTTP server before routing. |
| Device Pairing | Implemented (existing subsystem) | Hashed short-lived codes, QR with no reusable secret, approval/consumption and device/session revocation. Two existing pairing mechanisms remain distinct. |
| Network Profiles | Implemented | Encrypted snapshots of remote, HTTPS, file-access and bandwidth settings; validation and rollback. |
| Bandwidth Control | Implemented | PhoneServer process-local best-effort throttling with measured rates; not system-wide. |
| Dynamic DNS | Implemented | Provider interface/registry (DuckDNS, No-IP, custom HTTPS), Keystore-encrypted credentials, change detection, status/errors/last success, manual and scheduled updates. |
| Reverse Proxy | Implemented | Host-based rules, fixed loopback/private upstream literals, no open proxy/SSRF by design, bounded forwarding, optional access-password gate. |
| Tunnel Manager | Implemented (hand-off only) | Tailscale detection/local address/MagicDNS lookup and WireGuard config import/export with encrypted secrets. No VPN engine or consent bypass. |
| Tests + documentation | Implemented | API reference, central API docs/OpenAPI/index entries, corrected pairing docs, added/extended tests, full gate run. Manual device checks still pending. |

All code remains in Java/XML with the existing architecture. No SQL, Compose,
new dependency, second HTTP server, admin website or `/admin` route was added.
Stage 7 changes are present in the working tree and were **not committed or
pushed** because no explicit approval was given.

## Stage 7 changes

### Hardening/fixes

- `NetworkApi.java`: when remote management is enabled with `requireHttps`
  (default), non-loopback callers of `/api/v1/network/*` must use HTTPS; loopback
  and LAN-only use with remote management disabled are unchanged.
- `NetworkApi.java`: single `type=http` diagnostics now use the supplied
  `httpUrl` instead of treating a hostname/IP as a URL.
- `SimpleHttpServer.java`: reverse-proxy self-loop detection now includes the
  configured HTTPS listener port, not only the HTTP port.
- `DataApi.java`: the authenticated `/api/v1` index now lists the six network
  endpoints.

### Tests added or extended

- `NetworkApiAuthTest`: covers all six read routes anonymously/with
  `system.read`, admin-only diagnostics, HTTPS transport enforcement and the
  `httpUrl` diagnostics fix.
- `ReverseProxyClientTest`: covers refusing to proxy to the HTTPS listener port.
- `IpBlockStoreTest`: covers exact permanent blocks and temporary-rule expiry.
- `DdnsProviderRegistryTest`: DuckDNS URL encoding, No-IP credential encoding,
  custom placeholder replacement and HTTPS-only custom URL validation.
- `PairingPayloadTest`: QR payload field/no-secret contract and rejection of
  foreign payloads and invalid URIs.

### Documentation added/corrected

- `api-reference.md`: canonical network and pairing API contract.
- `stage7-final-status.md`: this report.
- `README.md`: links and final stage status.
- `stage3-ip-rules-device-pairing.md`: corrected QR payload and route names;
  distinguishes `/api/pair` from `/api/v1/remote/pairing/*`.
- `stage5-ddns-reverse-proxy.md`: notes HTTPS-port self-loop protection.
- `docs/api/http-api.md`: Advanced Networking API section and auth row.
- `docs/api/openapi.json`: six `/network/*` paths.

## Files changed

This is the cumulative Advanced Networking change set (Stages 1–7).

### Core server, API and service wiring

- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/DataApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/NetworkApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/NetworkOverviewApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/ReverseProxyClient.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/SimpleHttpServer.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/service/BootReceiver.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/service/ServerService.java`

### Data, diagnostics and security

- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/package-info.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/ConnectionHistoryStore.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/BandwidthLimiter.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/BandwidthSettings.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/BandwidthSettingsStore.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/NetworkProfile.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/NetworkProfileStore.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/NetworkSecretStore.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/ddns/DdnsConfig.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/ddns/DdnsProvider.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/ddns/DdnsProviderRegistry.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/ddns/DdnsReceiver.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/ddns/DdnsScheduler.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/ddns/DdnsStore.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/ddns/DdnsUpdater.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/ddns/PublicIpResolver.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/proxy/ProxyRule.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/proxy/ProxyRuleStore.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/tunnel/MagicDns.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/tunnel/TailscaleStatus.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/tunnel/TunnelClientDetector.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/tunnel/TunnelSettingsStore.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/tunnel/WireGuardConfig.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/tunnel/WireGuardConfigStore.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/security/IpBlockStore.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/diagnostics/NetworkDiagnostic.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/diagnostics/NetworkDiagnostics.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/diagnostics/package-info.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/ConnectionMonitor.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/ConnectionRecord.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/util/NetworkUtils.java`

### UI and resources

- `app/src/main/java/com/yadaventerprise/phoneserver/ui/main/DrawerSearch.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/main/MainActivity.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/main/SettingsFragment.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/AdvancedNetworkingActivity.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/BandwidthControlActivity.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/ConnectionMonitorActivity.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/DdnsActivity.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/NetworkDiagnosticsActivity.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/NetworkProfilesActivity.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/ReverseProxyActivity.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/TailscaleActivity.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/TunnelManagerActivity.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/WireGuardActivity.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/security/BlockedIpAdapter.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/security/BlockedIpsActivity.java`
- `app/src/main/res/layout/activity_advanced_networking.xml`
- `app/src/main/res/layout/activity_bandwidth_control.xml`
- `app/src/main/res/layout/activity_connection_monitor.xml`
- `app/src/main/res/layout/activity_ddns.xml`
- `app/src/main/res/layout/activity_network_diagnostics.xml`
- `app/src/main/res/layout/activity_network_profiles.xml`
- `app/src/main/res/layout/activity_reverse_proxy.xml`
- `app/src/main/res/layout/activity_tailscale.xml`
- `app/src/main/res/layout/activity_tunnel_manager.xml`
- `app/src/main/res/layout/activity_wireguard.xml`
- `app/src/main/res/layout/fragment_settings.xml`
- `app/src/main/res/layout/item_network_connection.xml`
- `app/src/main/res/layout/item_network_diagnostic.xml`
- `app/src/main/res/menu/nav_drawer_menu.xml`

### Tests

- `app/src/test/java/com/yadaventerprise/phoneserver/data/network/BandwidthSettingsTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/data/network/NetworkProfileTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/data/network/ddns/DdnsConfigTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/data/network/ddns/DdnsProviderRegistryTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/data/network/proxy/ProxyRuleTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/data/network/tunnel/TunnelHelperTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/data/network/tunnel/WireGuardConfigTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/data/security/IpBlockStoreTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/network/diagnostics/NetworkDiagnosticsTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/network/http/ConnectionMonitorTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/network/http/NetworkApiAuthTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/network/http/NetworkOverviewApiTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/network/http/ReverseProxyClientTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/network/pairing/PairingPayloadTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/ui/network/AdvancedNetworkingActivityTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/ui/network/ConnectionMonitorActivityTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/ui/network/NetworkDiagnosticsActivityTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/util/NetworkUtilsTest.java`

### Documentation

- `docs/README.md`
- `docs/api/http-api.md`
- `docs/api/openapi.json`
- `docs/advanced-networking/README.md`
- `docs/advanced-networking/architecture-audit.md`
- `docs/advanced-networking/stage1-network-overview-remote-access.md`
- `docs/advanced-networking/stage2-diagnostics-connection-monitor.md`
- `docs/advanced-networking/stage3-ip-rules-device-pairing.md`
- `docs/advanced-networking/stage4-profiles-bandwidth.md`
- `docs/advanced-networking/stage5-ddns-reverse-proxy.md`
- `docs/advanced-networking/stage6-tailscale-wireguard.md`
- `docs/advanced-networking/api-reference.md`
- `docs/advanced-networking/stage7-final-status.md`

## APIs added

All are served by the existing `SimpleHttpServer` and dispatched through
`DataApi`; no new listener or admin website exists.

| Method | Path | Authorization | Purpose |
|---|---|---|---|
| `GET` | `/api/v1/network/overview` | admin or `system.read` | Listener/address/TLS/remote-access overview. HTTPS required for non-loopback callers when remote management requires it. |
| `GET` | `/api/v1/network/connections` | admin or `system.read` | PhoneServer-only connection snapshot and counters; appends an aggregate history snapshot. |
| `GET` | `/api/v1/network/history?limit=N` | admin or `system.read` | Bounded aggregate snapshots (`1..120`, default `60`). |
| `GET` | `/api/v1/network/ddns` | admin or `system.read` | Credential-masked DDNS state. |
| `GET` | `/api/v1/network/proxy` | admin or `system.read` | Reverse-proxy enabled flag and rules. |
| `POST` | `/api/v1/network/diagnostics` | admin | One bounded check or the standard check set. |

No mutating network HTTP API was added. DDNS, proxy, profile, bandwidth, IP-rule
and tunnel settings are edited locally and stored in app-private encrypted JSON.

Existing pairing APIs surfaced by the hub are `POST /api/pair` (one-time code →
scoped editor token) and `/api/v1/remote/pairing/*` (admin-approved device
sessions). See [api-reference.md](api-reference.md) for exact shapes.

## Security decisions

- Single server and single authentication/rate-limit path: `SimpleHttpServer` →
  `DataApi`; `/api/v1/network/*` passes the global per-IP limit, then
  authentication, then token rate/concurrency/quota checks.
- Least privilege: five read routes require admin or `system.read`; diagnostics
  requires admin. The API index now lists all six routes.
- Transport: remote-management routes require HTTPS for non-loopback clients;
  Stage 7 applies the same rule to network management routes when remote
  management is enabled. Loopback/LAN-only operation is unchanged.
- Diagnostics cannot be used as an open proxy: DNS only resolves; ping/port/HTTP
  accept loopback/private IP literals only; public and link-local targets are
  rejected before sockets open; no redirects; TLS validation intact; bounded
  reads/timeouts.
- Reverse proxy is host-based with fixed loopback/private IP upstreams, no
  caller-supplied destination, bounded methods/headers/body/time, no redirects,
  no credential relay, optional access-password gate and self-loop protection
  for both HTTP and HTTPS listener ports.
- Credentials and WireGuard private/preshared keys use Android Keystore-backed
  `NetworkSecretStore` (`ks1:` ciphertext) inside encrypted atomic JSON; safe
  API JSON masks credentials and no secret is logged.
- IP rules are enforced before routing; loopback can never be blocked; narrow
  allow rules override block rules for recovery.
- Pairing uses hashed short-lived one-time codes; QR payloads carry no token,
  password, API token or private key; sessions/devices are revocable.
- Tunnel Manager is external-client hand-off only: no `BIND_VPN_SERVICE`, no
  `VpnService`, no tunnel start/stop, no VPN consent or background-limit bypass.
  `<queries>` only enables package visibility for detection/launch.
- No hardcoded credentials, SQL, Compose, new dependencies or `/admin` routes.

## Tests and build results

Observed in this working tree with Android SDK at `/tmp/android-sdk`:

- `git diff --check` — passed.
- `compileDebugJavaWithJavac testDebugUnitTest assembleDebug` — **BUILD
  SUCCESSFUL**.
- Unit tests: **108 suites, 490 tests, 0 failures, 0 errors, 196 skipped**.
  The skips are the repository's existing Robolectric/runtime guard in this
  aarch64 environment; they are not failures. New pure-JVM suites
  `DdnsProviderRegistryTest` (4), `IpBlockStoreTest` (5) and
  `ReverseProxyClientTest` (5) executed and passed. `NetworkApiAuthTest` and
  `PairingPayloadTest` are Robolectric-guarded and skipped here, but compile and
  are available on supported test runtimes.
- `lintDebug` — **FAILED on the pre-existing repository baseline only**: 16
  errors, 2354 warnings. The first error is unrelated
  `SystemNotifier.java:117 MissingPermission`; the remaining errors are in
  existing files such as `ServerService.java`, `TextFileViewerActivity.java`
  and project/token layouts. No Stage 7 error was introduced.

Manual on-device verification remains pending for all stages.

## Incomplete features and limitations

- **Public exposure:** the HTTP listener is still started on all interfaces and
  cleartext traffic remains globally allowed by the existing manifest/network
  security configuration. Stage 7 adds HTTPS enforcement for remote network
  management but does not turn off the legacy HTTP listener, redirect HTTP to
  HTTPS or add automatic port forwarding/NAT traversal.
- **Addresses:** Overview shows the configured HTTPS `publicUrl` and local/private
  addresses; it does not discover a public IP or prove the listener is reachable
  from the internet. DDNS public-IP detection is informational only.
- **DDNS:** depends on third-party HTTPS echo services and provider reachability;
  alarms are inexact; no network-change-triggered update exists.
- **Reverse proxy:** only selected methods/headers/status/body are forwarded;
  no WebSockets, streaming or arbitrary upstream header relay. Rules are
  host-based and upstreams are IP literals only. `requireAuth=false` is an
  explicit admin choice, and separate legacy routes are not covered by the DataApi
  rate limiter.
- **Profiles:** snapshot only remote management, HTTPS, file/WebDAV remote-access
  flag and bandwidth. They do not manage DDNS/proxy/tunnel/IP rules and do not
  restart listeners; changing HTTPS config does not by itself start/stop HTTPS.
- **Bandwidth:** process-local best-effort throttling on PhoneServer transfer
  streams; not OS-level QoS, not per-device accounting, and rates are not
  persisted as history.
- **IP rules:** IPv6 supports exact addresses, not prefix CIDRs; `allow` wins over
  `block`; rule edits are not separately audited.
- **Pairing:** two mechanisms coexist. Legacy `/api/pair` issues a scoped editor
  token without the remote-management admin approval step; the remote approval
  flow does not increment an attempt counter on public status polling. Both are
  rate limited where exposed publicly.
- **Diagnostics:** DNS may resolve public hostnames (no socket connection is made
  from that result); Android ICMP may make ping fail even for a reachable host;
  HTTP checks require an IP literal and therefore cannot test hostname-based
  local services.
- **Connections:** records and counters are process-local and reset on process
  death; persistent history contains bounded aggregate snapshots, not every
  connection.
- **Tunnels:** Tailscale data is limited to locally visible interfaces, not
  tailnet peer/login state; MagicDNS resolution is not reachability. WireGuard
  configuration is import/export/hand-off only: no keypair generation, QR config
  transfer, tunnel activation, import into the external app, config count/size
  limits or endpoint reachability check.
- **Storage hardening:** `NetworkSecretStore` returns an empty value if Keystore
  encryption/decryption fails, which can silently lose a secret; encrypted JSON
  files use an app-private local `.key` scheme rather than Keystore-wrapped file
  keys. Both are pre-existing design limitations outside the new API surface.
- **Lint:** the repository-wide `lintDebug` baseline still fails; no lint baseline
  file or unrelated code cleanup was introduced in this stage.
- **Commit state:** Stage 7 changes are uncommitted. No commit or push was made
  without explicit approval.
