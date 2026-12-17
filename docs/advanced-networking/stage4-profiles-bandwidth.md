# Stage 4 - Network Profiles and Bandwidth Control

## Scope

This stage adds saved network profiles and PhoneServer-only transfer throttling. It reuses existing settings stores and the single existing HTTP server. No SQL, no second server, no Compose, no `/admin` routes.

## Network Profiles

**Storage:** `data/network/NetworkProfileStore.java` (`files/network/profiles.json`, encrypted atomic JSON, app-private).

**Profile model (`NetworkProfile`):** id, name, type (`lan`, `remote`, `private_tunnel`, `custom`), timestamps, and a snapshot of:
- `RemoteSettings` (remote management flags/sessions/pairing/lockout settings)
- `HttpsConfig` (HTTPS enabled/port/hostname/public URL/local IP setting)
- `ContentStore` file/WebDAV remote access flag (`allowRemoteFileAccess`)
- `BandwidthSettings`

**Presets:**
- **LAN**: remote management off, HTTPS off, remote file access off (safe local default).
- **Remote**: remote management on, HTTPS required on, HTTPS enabled, pairing allowed, server control/file access off by default.
- **Private tunnel**: constrained remote preset (remote management on + HTTPS required/enabled, pairing allowed, server control/file access off). Tunnel setup remains external/manual; the profile does not create a VPN/tunnel.
- **Custom**: safe defaults; user can save current settings as a named custom profile.

**Validation / safe activation:**
- Rejects missing/unsafe config (name required; remote management cannot be enabled without `requireHttps`; remote management cannot be enabled unless HTTPS is enabled; port range validated; bandwidth values clamped).
- Apply is synchronized and captures previous working config (remote settings, HTTPS config, file-access flag, bandwidth settings, active profile id). On any apply/save failure it rolls back the previous config and re-applies the previous bandwidth limiter state.
- Profile deletion does not change current running settings.

**UI:** `ui/network/NetworkProfilesActivity` (list/apply/delete, add preset, save current). Linked from Advanced Networking hub.

## Bandwidth Control

**Storage:** `data/network/BandwidthSettingsStore.java` (`files/network/bandwidth.json`, encrypted atomic JSON, app-private).

**Model (`BandwidthSettings`):** `enabled`, `downloadKbps` (0=unlimited), `uploadKbps` (0=unlimited). Values are clamped.

**Enforcement (PhoneServer only):**
- `data/network/BandwidthLimiter.java` is a process-local limiter/counter.
- `SimpleHttpServer.CountingInputStream`/`CountingOutputStream` apply upload/download throttling and record actual bytes transferred by the PhoneServer HTTP/HTTPS handlers.
- `ServerService` refreshes limiter config on server start.
- This limits only PhoneServer socket transfer rates in this app process. It does **not** claim system-wide bandwidth control and does not affect other apps.

**Actual usage shown:** current download/upload rate (rolling sample), total bytes sent to clients, total bytes received from clients, sample window. Stats can be reset from UI.

**UI:** `ui/network/BandwidthControlActivity` (enable, set kbps limits, save, refresh/reset measured stats). Linked from Advanced Networking hub.

## Files changed

- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/BandwidthSettings.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/BandwidthSettingsStore.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/BandwidthLimiter.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/NetworkProfile.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/network/NetworkProfileStore.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/SimpleHttpServer.java` (throttle/count transfer bytes)
- `app/src/main/java/com/yadaventerprise/phoneserver/service/ServerService.java` (refresh limiter on start)
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/BandwidthControlActivity.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/NetworkProfilesActivity.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/AdvancedNetworkingActivity.java`
- `app/src/main/res/layout/activity_bandwidth_control.xml`
- `app/src/main/res/layout/activity_network_profiles.xml`
- `app/src/main/res/layout/activity_advanced_networking.xml`
- `app/src/main/AndroidManifest.xml`
- tests: `BandwidthSettingsTest`, `NetworkProfileTest`

## Verification

- Targeted unit tests passed: `BandwidthSettingsTest`, `NetworkProfileTest`.
- Full gate (`compileDebugJavaWithJavac testDebugUnitTest assembleDebug lintDebug`): see Stage 4 report / task result (lint may still fail on pre-existing unrelated baseline issues).

## Limitations

- Bandwidth limiting is best-effort per-byte throttling in server stream wrappers; it is not a kernel-level QoS scheduler and applies only to PhoneServer transfers.
- Rates are process-local counters (reset on process death / manual reset); they are not persisted as historical billing data.
- Profiles snapshot selected network settings only (remote/HTTPS/file access/bandwidth). They do not change DDNS/proxy/tunnel config (not implemented yet) and do not start/stop listeners by themselves beyond the normal saved settings behavior.
- Applying a remote/private-tunnel profile requires HTTPS to be enabled/configured first; the app validates and rolls back on invalid activation but does not provision certificates/Tailscale/WireGuard automatically.
