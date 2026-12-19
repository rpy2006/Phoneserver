# Phase 5 implementation report — trusted devices

Date: 2026-12-19
Status: implemented, built and tested.

## Scope

- One trust-transition service shared by the local Security Center and the
  remote HTTP API.
- Local pairing approval now registers the trusted device (previously only the
  API path did).
- Device revocation always ends every session for that device and records a
  real security event.
- Local reauthentication is required before reauthorizing or revoking a device.

## Delivered code

| File | Change |
|---|---|
| `data/remote/TrustedDeviceService.java` | New shared service. `approvePairing` registers the device, approves the request and rolls back the registration if approval races/fails. `revokeDevice` captures the bound session id before clearing it, revokes it and all sessions for the device identity, then appends a `device_revoked` event with the session count. |
| `data/remote/RemotePairingStore.java` | `approve()` now only accepts PENDING requests; double approval can no longer reassign a device id. |
| `data/remote/RemoteDeviceStore.java` | New `remove(id)` used for atomic approval rollback. |
| `data/security/SecurityEvent.java` | New real event types `device_approved` and `device_revoked`. |
| `network/http/RemoteApi.java` | Pairing approval and device revocation delegate to the service; remote audit entries are still written by the API. |
| `ui/remote/DevicePairingActivity.java` | Local approval uses the service, so paired devices now appear as trusted. |
| `ui/remote/RegisteredDevicesActivity.java` | Revocation uses the service; revoke/disconnect require local biometric/password reauth; revocation text explains that it cannot be undone without pairing again. |
| `ui/remote/TrustedDevicesActivity.java` + layout | New ASC-facing device-trust screen: summary, pair entry point, rename, reauthorize (reauth), revoke (reauth). |
| `ui/security/AdvancedSecurityCenterActivity.java` + layout | New **Trusted Devices** and **Pair a New Device** rows and a trusted-device overview count. |

## Security properties

- No code path can create a trusted device without an approved pairing request.
- A revoked device cannot keep a live session: both its bound session and all
  sessions for its identity are revoked in one operation.
- Revocation is explainable: the security event records the device id, session
  count and the local/remote reason.
- Reauthorization and revocation require local reauthentication; biometrics
  never replace server-side trust checks.

## Tests

New: `TrustedDeviceServiceTest` (approval registration, reported-name use,
double-approval rejection, complete session revocation, unknown-device no-op),
`TrustedDevicesActivityTest` (rendering, no token material). Extended
`AdvancedSecurityCenterActivityTest`.

Verification: `testDebugUnitTest` — **557 tests, 205 host-skipped, 0 failures,
0 errors**. Pairing and Remote API regression tests remain green.
