# Advanced Networking architecture audit

## Navigation

- [Advanced Networking index](README.md)
- [Stage 1 report](stage1-network-overview-remote-access.md)
- [Existing architecture](../architecture/overview.md)
- [Remote access guide](../features/remote-access.md)
- [Security overview](../security/overview.md)

This audit was performed before any Advanced Networking code was changed. It
records the reusable infrastructure and the constraints that shaped Stage 1.

## Server and service

- `service/ServerService.java` owns the foreground service, wake lock, uptime
  state, the HTTP listener (`PORT = 8080`) and an optional HTTPS listener built
  with a second `SimpleHttpServer` instance and an `SSLContext`.
- `service/ServerRestartManager.java` coordinates safe stop/start/restart with
  health checks and cooldown. `BootReceiver` and `ServerWatchdog` restore the
  desired running state.
- `network/http/SimpleHttpServer.java` is the only file/website HTTP server. It
  provides bounded headers/body, client timeouts, a client semaphore, IP block
  checks, suspicious-path checks, access logging and per-request auth helpers.
- `network/http/DataApi.java` is the authenticated `/api/v1` facade. It supplies
  per-IP and per-token rate limits, quotas, concurrency limits, CORS handling,
  bearer/admin authentication, permissions and JSON error conventions.
- `network/http/WebDavHandler.java`, `ShareHandler.java` and `PairingApi.java`
  are delegated surfaces under the same server.

Stage 1 deliberately adds routes to `DataApi`; it does not create another
server, listener or admin web app.

## HTTPS, addresses and certificates

- `network/tls/HttpsConfig.java` holds `enabled`, `port`, `hostname`,
  `publicUrl` and `includeLocalIps`. `publicUrl` is validated as an HTTPS origin
  with no path/query/fragment/userinfo.
- `network/tls/HttpsConfigStore.java` persists that config as encrypted atomic
  JSON at `files/network/https-config.json`.
- `network/tls/TlsCertificateStore.java` persists the generated/imported TLS
  identity as encrypted JSON at `files/network/tls-identity.json`.
- `util/NetworkUtils.java` previously returned only the first non-loopback IPv4
  address. Stage 1 added an address-listing/classification helper alongside it
  without changing the existing method's contract.
- `HttpsConfig.qrBaseUrl()` and `shareBaseUrl()` prefer a configured public
  origin, then a LAN IP; they do not discover a public IP or perform NAT
  traversal.

## Authentication, authorization and remote access

- The legacy file API uses `ContentStore.getAllowRemoteAccess()` as its master
  switch and `ContentStore.getPassword()`, bearer API tokens or HTTP Basic for
  authentication.
- The remote-management module uses `data/remote/RemoteSettingsStore.java`
  (`files/remote/settings.json`, encrypted) with `enabled=false` by default,
  `requireHttps=true`, `allowPairing=true`, `allowRemoteFiles=false` and
  `allowServerControl=false`.
- `network/http/RemoteApi.java` implements login, sessions, short-lived pairing,
  device approval, users/roles, audit, settings, server control and remote
  files. It enforces HTTPS for non-loopback clients when `requireHttps` is on
  and records denied access in `RemoteAuditStore`.
- `data/remote/RemoteSessionStore.java`, `RemoteUserStore.java`,
  `RemoteDeviceStore.java`, `RemotePairingStore.java` and `RemoteAuditStore.java`
  use app-private encrypted JSON under `files/remote/`.
- Bearer tokens are stored as hashes; pairing QR payloads contain a short-lived
  code only, never a token or password.

There are two distinct switches named "remote access" in the existing app:
the file/WebDAV `allow_remote_access` preference and the remote-management
`RemoteSettings.enabled` setting. Stage 1 surfaces both with distinct labels and
does not merge or override either one.

## UI and storage patterns

- `ui/remote/RemoteAccessSettingsActivity.java` and
  `res/layout/activity_remote_access_settings.xml` already implement safe
  editing of `RemoteSettings`, including confirmation for HTTP or server-control
  changes.
- `ui/remote/RemoteManagementActivity.java` is the existing hub for remote
  users, roles, devices, pairing, files, audit and settings.
- `ui/security/HttpsSetupActivity.java` configures the HTTPS listener and cert.
- `ui/security/WebDavActivity.java` exposes the legacy file-access switch.
- `ui/main/MainActivity.java`, `ui/main/DrawerSearch.java`,
  `ui/main/SettingsFragment.java`, `res/menu/nav_drawer_menu.xml` and
  `res/layout/fragment_settings.xml` are the navigation entry points.
- Home-themed screens use `Theme.PhoneServer.Home`, `@color/home_*` tokens,
  `@drawable/bg_home_card`, rounded icon circles and a simple
  header/back/refresh + `ScrollView` layout. `values-night/colors.xml` overrides
  the same tokens for dark mode.
- `data/database/JsonStorage.java` provides atomic JSON writes with optional
  AES/GCM encryption using an app-private per-directory key. `SecurityPaths`
  and the feature-specific path helpers best-effort restrict file permissions.

Stage 1 therefore adds one hub activity and reuses every existing settings
store. It adds no third configuration source of truth.

## Constraints and risks

- Android VPN consent and background-execution limits must never be bypassed;
  tunnel work will use the installed Android Tailscale client where available.
- Public exposure is opt-in; no automatic port forwarding, DDNS registration or
  admin-port exposure is implemented or implied.
- HTTP remains available on `8080`; remote-management requests from non-loopback
  addresses require HTTPS by default. Any `requireHttps=false` state is treated
  as a warning, never as a recommended configuration.
- Remote login attempt state is partly in-memory and resets on process death.
- `NetworkUtils.getLocalIpAddress()` chooses the first IPv4 interface; multiple
  Wi-Fi/cellular/VPN interfaces can be ambiguous. The new address list shows all
  active non-loopback addresses with kind and interface name.
- Reverse proxy work must constrain upstream hosts/ports, prevent open-proxy and
  SSRF behaviour, and validate TLS certificates.
- WireGuard private keys must not be stored in plain JSON. Import/export must be
  explicit and integration limits stated plainly.

## Verification basis

Before changes, the baseline `compileDebugJavaWithJavac`, `testDebugUnitTest`
and `assembleDebug` gate passed. See the Stage 1 report for post-change results.
