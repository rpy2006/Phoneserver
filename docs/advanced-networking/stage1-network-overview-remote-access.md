# Stage 1: Network Overview and Remote Access

## Navigation

- [Advanced Networking index](README.md)
- [Architecture audit](architecture-audit.md)
- [Remote access guide](../features/remote-access.md)
- [Remote access API](../api/remote-api.md)
- [HTTPS setup](../security/overview.md)

**Status: implemented and build-tested.** Stage 1 adds a read-only network
overview and surfaces the existing remote-access subsystem inside the app. It
does not add a second HTTP server, an admin website, new credentials or a new
configuration store.

## What was implemented

### In-app Advanced Networking hub

- New activity:
  `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/AdvancedNetworkingActivity.java`
- New layout:
  `app/src/main/res/layout/activity_advanced_networking.xml`
- Registered in `app/src/main/AndroidManifest.xml` with
  `Theme.PhoneServer.Home` and `android:exported="false"`.
- Reachable from:
  - the drawer item `nav_drawer_advanced_networking`;
  - a new row in Server Settings (`row_advanced_networking`);
  - `DrawerSearch` alias `advanced networking overview remote access addresses`.

The hub refreshes on resume and on demand. Loading happens on a background
thread, then results are posted to the UI thread. It shows:

- HTTP listener state, port and URL;
- legacy LAN file-access master switch (`Allow remote access`);
- HTTPS listener state, port, URL, configured public origin, certificate
  availability and a shortened fingerprint;
- uptime from `ServerService`;
- local IPv4, configured public URL and every active non-loopback address with
  interface, family and kind;
- remote-management state, HTTPS requirement, pairing, remote files, server
  control and session lifetime;
- an explicit warning when remote management is enabled without both HTTPS and
  `requireHttps`.

Configuration rows open the existing `RemoteAccessSettingsActivity`,
`HttpsSetupActivity` and `RemoteManagementActivity`. No existing setting is
duplicated or silently changed.

### Protected overview API

Added `GET /api/v1/network/overview`, implemented in
`network/http/NetworkOverviewApi.java` and dispatched from `DataApi`.

- It is served by the existing `SimpleHttpServer`/`DataApi` stack.
- It requires the existing admin credential or a bearer token with `system.read`.
- It inherits global and per-token rate limits, concurrency and quota checks,
  JSON error handling and access logging.
- There is no anonymous route and no `/admin` route.

Response shape:

```json
{
  "listeners": {
    "http": {
      "running": true,
      "port": 8080,
      "localUrl": "http://192.168.1.20:8080",
      "remoteFileAccessEnabled": true
    },
    "https": {
      "running": true,
      "enabledInConfig": true,
      "port": 8443,
      "publicUrl": "",
      "publicAddressKind": "none",
      "certificateAvailable": true,
      "certificateFingerprint": "AA:BB:...",
      "localUrl": "https://192.168.1.20:8443"
    }
  },
  "addresses": [
    {
      "interface": "wlan0",
      "address": "192.168.1.20",
      "family": "ipv4",
      "kind": "private"
    }
  ],
  "localAddress": "192.168.1.20",
  "publicAddress": null,
  "uptimeMillis": 123456,
  "remoteAccess": {
    "enabled": false,
    "requireHttps": true,
    "allowPairing": true,
    "allowRemoteFiles": false,
    "allowServerControl": false,
    "sessionTtlMinutes": 720,
    "deviceSessionTtlDays": 7,
    "pairingTtlMinutes": 10,
    "safeForPublicUse": false
  }
}
```

`publicUrl` and `publicAddress` reflect the configured HTTPS origin only. They
are not proof that the phone is reachable from the internet. `publicAddressKind`
classifies an IP-literal origin without a DNS lookup; hostnames are reported as
`hostname`.

### Address classification helper

`util/NetworkUtils.java` gained `getNetworkAddresses()` and `classify(...)`
while preserving the existing `getLocalIpAddress()` contract. Address kinds are
`loopback`, `private`, `link-local` and `public`. IPv4 RFC 1918 ranges, IPv6
unique-local `fc00::/7`, legacy site-local `fec0::/10` and link-local ranges are
handled. The list is sorted by interface name for stable display and skips
loopback, multicast and down interfaces.

## Security decisions

- The overview is read-only and authenticated. It never returns passwords,
  tokens, pairing codes, private keys or the TLS private key.
- A certificate fingerprint is useful for trust decisions and is not a secret.
- The configured public URL is validated by the existing `HttpsConfig.cleanUrl`
  as an HTTPS origin; the overview does not fetch or probe it.
- No automatic exposure is performed. HTTPS remains opt-in, remote-management
  remains disabled by default, and `allowRemoteFiles`/`allowServerControl`
  remain disabled by default.
- The UI distinguishes the legacy file-access switch from remote-management
  enablement, avoiding a false "remote access is on" claim.
- Unknown/invalid numeric values continue to be clamped by the existing
  `RemoteSettings.fromJson`; Stage 1 does not relax any range.
- No Android VPN permission, background-execution restriction or lock-screen/
  device-admin control is bypassed.
- No new dependency, SQL database, Compose UI, service or listener was added.

## Files changed

Modified:

- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/DataApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/main/DrawerSearch.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/main/MainActivity.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/main/SettingsFragment.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/util/NetworkUtils.java`
- `app/src/main/res/layout/fragment_settings.xml`
- `app/src/main/res/menu/nav_drawer_menu.xml`

Added:

- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/NetworkOverviewApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/AdvancedNetworkingActivity.java`
- `app/src/main/res/layout/activity_advanced_networking.xml`
- `app/src/test/java/com/yadaventerprise/phoneserver/network/http/NetworkOverviewApiTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/ui/network/AdvancedNetworkingActivityTest.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/util/NetworkUtilsTest.java`
- `docs/advanced-networking/README.md`
- `docs/advanced-networking/architecture-audit.md`
- `docs/advanced-networking/stage1-network-overview-remote-access.md`

No existing user-data format, stored credential, endpoint behaviour or
protected file was changed.

## APIs added

| Method | Path | Authorization | Purpose |
|---|---|---|---|
| `GET` | `/api/v1/network/overview` | Admin credential or bearer token with `system.read` | Read-only listener, address, certificate and remote-access summary. |

No legacy endpoint was removed or renamed.

## Verification

Baseline before changes:

- `compileDebugJavaWithJavac`, `testDebugUnitTest`, `assembleDebug`: passed.

After Stage 1:

```sh
ANDROID_HOME=/tmp/android-sdk ANDROID_SDK_ROOT=/tmp/android-sdk \
  bash ./gradlew compileDebugJavaWithJavac testDebugUnitTest assembleDebug lintDebug --console=plain
```

Observed:

- `compileDebugJavaWithJavac`: passed.
- `testDebugUnitTest`: passed — **430 tests, 0 failures, 0 errors, 190 skipped**.
  The baseline was 427 tests; the three new tests are address classification,
  public-origin classification and UI formatting.
- `assembleDebug`: passed. APK produced at
  `app/build/outputs/apk/debug/app-debug.apk`.
- `lintDebug`: failed with **16 pre-existing errors and 2133 warnings**. The
  first is `SystemNotifier.java:117` `MissingPermission`. No error is reported
  in any new Stage 1 file. These are unrelated pre-existing findings and were
  not introduced or "fixed" as part of this stage.

On this aarch64 host, 190 Robolectric tests are skipped by the existing
`DataTestSupport.assumeRobolectricRuntimeSupported()` guard; that is unchanged.

## Limitations and not yet implemented

- No public-IP discovery, NAT traversal, DDNS registration or tunnel endpoint
  detection. "Public address" means the configured HTTPS origin only.
- `getLocalIpAddress()` still returns the first non-loopback IPv4 address; the
  new overview list is the more complete view.
- Remote device pairing exists from Phase 7, but Stage 1 did not add or change a
  QR pairing flow. The existing short-lived, single-use flow remains in
  `/api/v1/remote/pairing/*`.
- Dynamic DNS, reverse proxy, tunnel manager, diagnostics, connection monitor,
  bandwidth control, IP rules, WireGuard config and network profiles are not
  implemented yet. The UI says so explicitly.
- Manual on-device verification is still pending. It should confirm that the
  hub opens from both entry points, refreshes while the server is stopped and
  running, shows the actual Wi-Fi address, and warns when remote management is
  enabled without HTTPS.
- No commit or push has been made for Stage 1.

## Next stage

Stage 2 will add asynchronous Network Diagnostics and a bounded, measurable
Connection Monitor for PhoneServer-owned connections only. It will reuse the
same authenticated `/api/v1` surface and home-themed UI patterns.
