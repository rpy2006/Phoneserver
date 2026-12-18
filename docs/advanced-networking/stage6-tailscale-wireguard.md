# Stage 6 - Tunnel Manager (Tailscale and WireGuard)

## Scope

This stage adds a Tunnel Manager that detects external VPN clients, reports the state that is locally observable, and stores WireGuard configuration for hand-off to an external client. **PhoneServer does not contain a VPN engine.** It does not request `BIND_VPN_SERVICE`, does not start or stop a tunnel, and does not bypass Android VPN consent, background limits or network-change restrictions.

## Tailscale

**Files**
- `data/network/tunnel/TunnelClientDetector.java` — detects the installed client (`com.tailscale.ipn`), version and launcher via `PackageManager`.
- `data/network/tunnel/TailscaleStatus.java` — enumerates local network interfaces for a `tailscale*` interface or a 100.64.0.0/10 address. No daemon state, peer list, login state or keys are read.
- `data/network/tunnel/MagicDns.java` + `TunnelSettingsStore.java` — configurable MagicDNS suffix (default `ts.net`) and strict hostname validation; DNS is resolved through the existing bounded `NetworkDiagnostics.dns()` helper.
- `ui/network/TailscaleActivity.java` + `res/layout/activity_tailscale.xml` — client status, local address, explicit "Open Tailscale" hand-off, MagicDNS lookup and setup instructions.

**What is real:** package detection, locally visible tunnel address, a bounded DNS lookup, and an explicit app launch.
**What is not available here:** tailnet peer list, login/logout, tailscale up/down, and any guarantee of reachability. Those require the Tailscale app.

## WireGuard

**Files**
- `data/network/tunnel/WireGuardConfig.java` — parser/serializer for the standard `[Interface]` / `[Peer]` INI-style format. Validates 32-byte base64 keys, IP/CIDR literals, endpoints and keepalive values; rejects hostnames in interface/allowed-IP fields.
- `data/network/tunnel/WireGuardConfigStore.java` — encrypted app-private `files/network/wireguard.json`. Private and preshared keys are Keystore-encrypted before being written; decrypted only in memory for display/export.
- `ui/network/WireGuardActivity.java` + `res/layout/activity_wireguard.xml` — client detection, config import, saved list, delete and on-demand export.

**Export behaviour:** "Show" renders the standard config text including the private key on screen so the user can copy it into the WireGuard app. Keys are never logged or written to plain JSON. The UI warns the user to clear the clipboard after copying.

**Compatibility:** the generated text is standard WireGuard config syntax for the official Android client or any compliant client. PhoneServer does not import keys into that app, does not generate keypairs, and does not activate a tunnel.

## Manifest

- `<queries>` entries for `com.tailscale.ipn` and `com.wireguard.android` are required for package visibility on Android 11+.
- Three non-exported activities: `TunnelManagerActivity`, `TailscaleActivity`, `WireGuardActivity`. No new permissions and no VPN service declaration.

## Tests

- `WireGuardConfigTest`: valid parsing, missing interface, invalid private key, hostname rejection in allowed IPs, bad endpoint, export redaction.
- `TunnelHelperTest`: Tailscale address/interface detection, MagicDNS suffix normalization and suffix-restricted name validation, stable client labels.

## Limitations

- Detected addresses come from local interfaces only; they do not prove an active connection or that PhoneServer is reachable from the tailnet.
- DNS resolution of a MagicDNS name is not a connectivity or port check.
- WireGuard configs are stored for hand-off only. Importing/exporting a config does not configure or start a tunnel; the user must use an external client and grant that client VPN permission.
- No keypair generation, QR config transfer, or automatic re-import into external clients is implemented.
- The MagicDNS lookup is restricted to names under the configured suffix; other DNS names should use the existing Network Diagnostics screen (which itself restricts connection checks to local literals).

## Verification

Observed on this working tree (Android SDK at `/tmp/android-sdk`):

- `git diff --check` — passed.
- `compileDebugJavaWithJavac testDebugUnitTest assembleDebug` — **BUILD SUCCESSFUL**. 480 tests total, 0 failures/errors, 192 pre-existing Robolectric tests skipped in this environment (288 executed). Stage 6 targeted suites: `WireGuardConfigTest`, `TunnelHelperTest` — all passed.
- `lintDebug` — **FAILED on the pre-existing repository baseline only**: 16 errors (first: unrelated `SystemNotifier.java:117 MissingPermission`), 2354 warnings. No Stage 6 file appears in any lint error; Stage 6 contributes warnings only (hardcoded UI text, missing content descriptions/autofill hints, `Switch` vs `SwitchCompat`) consistent with the existing codebase.

Manual on-device verification is still pending: installing Tailscale/WireGuard, confirming detected interfaces and launched clients, and a real MagicDNS lookup.
