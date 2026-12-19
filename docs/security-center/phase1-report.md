# Phase 1 implementation report — MFA foundation and Security Center hub

Date: 2026-12-18
Branch: `main`
Base commit: `8305b7d` (Advanced Networking work; unchanged by this phase)
Commit status: **not committed, not pushed**

## Goal

Add reusable, encrypted TOTP/recovery-code foundations and a local Security
Center entry point without duplicating existing authentication, storage,
logging, navigation, or HTTP infrastructure.

## Delivered code

### MFA foundation (`data/security`)

| File | Purpose |
|---|---|
| `TotpUtil.java` | RFC 6238 verification (SHA1/SHA256/SHA512), Base32 secret generation/normalization, `otpauth://` provisioning URI, constant-time code comparison. No new dependency. |
| `RecoveryCodes.java` | Crockford-style single-use code generation, normalization/format validation, domain-separated SHA-256 hashing. Plaintext codes are never stored. |
| `SecuritySecretStore.java` | Android Keystore AES-GCM wrapper with `ks1:`/`ks2:` versioned ciphertext, legacy decrypt support, migration helper, and loud failures on KeyStore/format errors. Keys stay in Android Keystore, not app files. |
| `SecretBox.java` | Narrow encryption seam used by MFA state. Production delegates to `SecuritySecretStore.BOX`; tests inject a pure-JVM equivalent. |
| `MfaState.java` | Versioned, defaulting JSON state: encrypted secret, hashed recovery codes, TOTP parameters, failure count, lockout and usage timestamps. An `enabled` flag without encrypted secret is silently downgraded to off. |
| `MfaStore.java` | Enrollment confirmation, TOTP verification, atomic single-use recovery consumption, five-attempt/60-second local lockout, disable/wipe, and cached encrypted persistence through `JsonStorage`/`SecurityPaths`. |
| `SecurityPaths.java` | Added `files/security/mfa.json`. |
| `SecurityEvent.java` | Added real MFA event types (`mfa_enabled`, `mfa_disabled`, `mfa_failure`, `recovery_used`). |

### UI and navigation

| File | Purpose |
|---|---|
| `AdvancedSecurityCenterActivity.java` | Forest-green hub: Security Overview, Two-Factor Authentication, Biometric Authentication, existing events/IP-rules and Classic Security Center. Counts events from `SecurityEventStore` over the last seven days; no fabricated status. |
| `TwoFactorAuthActivity.java` | Local enrollment with QR and manual secret, 6-digit verification, recovery-code display, one-time recovery verification, disable/reset, and redacted event logging. |
| `BiometricReauth.java` | `BiometricPrompt` (strong class) local reauthentication for sensitive local actions; falls back to the existing access password when biometrics are unavailable. Biometric results never reach the HTTP server. |
| `activity_advanced_security_center.xml`, `activity_two_factor_auth.xml` | Existing `Theme.PhoneServer.Home` card/row patterns and home palette. |
| `AndroidManifest.xml` | Registered the two new activities, added `USE_BIOMETRIC`. |
| `nav_drawer_menu.xml`, `MainActivity.java`, `DrawerSearch.java` | Added drawer item **Advanced Security Center** and its search aliases. |
| `activity_security_center.xml`, `SecurityCenterActivity.java` | Added an **Advanced** header button linking to the new hub. |
| `app/build.gradle` | Added `androidx.biometric:biometric:1.1.0`. QR rendering uses the existing ZXing dependencies. |

## Behavior and safety notes

- MFA secrets are stored as Keystore-backed ciphertext; recovery codes are stored
  only as hashes. No plaintext secret, TOTP code, recovery code, session token,
  auth header, or encryption key is logged or written to JSON by this phase.
- Recovery codes are shown once at generation. Reuse is rejected because the
  hash is removed atomically inside the same synchronized operation.
- Invalid/expired TOTP codes and invalid/reused recovery codes are rejected and
  counted; five failures trigger a short local lockout.
- Disabling MFA wipes the secret and all recovery hashes; old codes stop working.
- Biometrics are strictly a **local reauthentication** gate for sensitive local
  security changes. They do not replace or weaken server-side authentication,
  token policy, RBAC, or object authorization.
- The hub's overview is derived from real local state and real event counts.
  Sections not yet implemented are labeled pending in the documentation; the UI
  does not claim they are active.
- Phase 1 does **not** enforce MFA on `/api/v1` password auth or remote login,
  does not change plaintext admin-password storage, legacy Basic auth, empty
  password policy, session idle timeout, request routing, or HTTP authorization.
  These remain documented gaps for later phases.

## Tests

New test files:

- `data/security/TotpUtilTest.java` — RFC 6238 vectors, invalid/expired codes,
  Base32 normalization.
- `data/security/RecoveryCodesTest.java` — format, normalization and hashing.
- `data/security/MfaStateTest.java` — safe JSON defaults, no plaintext secret.
- `data/security/MfaStoreTest.java` — enrollment confirmation, invalid/expired
  TOTP, single-use recovery, lockout, disable/wipe.
- `data/security/InMemorySecretBox.java` — test-only AES-GCM box with the same
  ciphertext contract as production; avoids host Keystore dependence.
- `ui/security/AdvancedSecurityCenterActivityTest.java` — hub renders and does
  not expose ciphertext.
- `ui/security/TwoFactorAuthActivityTest.java` — enrollment hidden initially
  and no secret displayed.

Targeted security suite after the final fixes: **all security-package tests
passed** (including `TotpUtilTest`, `RecoveryCodesTest`, `MfaStateTest`, and
`MfaStoreTest`; 0 failures, 0 errors).

## Verification

Command:

```bash
ANDROID_HOME=/tmp/android-sdk ANDROID_SDK_ROOT=/tmp/android-sdk \
  bash ./gradlew compileDebugJavaWithJavac testDebugUnitTest assembleDebug lintDebug --console=plain
```

Results:

- `compileDebugJavaWithJavac`: **success**.
- `testDebugUnitTest`: **success** — 516 tests, 196 host-skipped, 0 failures,
  0 errors.
- `assembleDebug`: **success** — debug APK generated at
  `app/build/outputs/apk/debug/app-debug.apk`.
- `lintDebug`: **failed on the pre-existing baseline** — 16 errors, 2422
  warnings; first error is the already-known `SystemNotifier.java:117
  MissingPermission`. The error count is unchanged from the Stage 7 baseline
  (16); warning count increased from 2354 to 2422 due to the new UI layouts and
  hardcoded text, matching the project's existing non-localized UI pattern.
  No new lint error was introduced by this phase.

No manual on-device verification was performed in this phase. MFA enrollment,
BiometricPrompt behavior and local lockout should be exercised on a real device
before release.

## Next phase candidates (not yet implemented)

1. Enforce MFA on remote login and/or `/api/v1` password auth with a pending
   challenge, keeping API tokens and remote sessions intact.
2. Migrate the existing plaintext admin password to `SecuritySecretStore` using
   a one-time read/migrate, preserving getter signatures.
3. Add idle timeout and session listing/revocation on top of
   `RemoteSession.lastSeenAt`.
4. Add explainable event reasons and persisted sub-threshold failure state.
5. Extend file-access audit tuples, security notifications, API abuse/access-log
   views, and the centralized zero-trust pipeline.
