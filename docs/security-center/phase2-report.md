# Phase 2 implementation report — enforce MFA on interactive logins

Date: 2026-12-18
Status: implemented, built and tested; **not committed or pushed**

## Scope

Phase 1 created the encrypted TOTP/recovery-code subsystem but MFA was only a
local UI gate. Phase 2 makes it a real second factor for the two interactive
password login paths without changing token-based or session-based access:

- `/api/v1/*` with the shared admin password (`X-Auth-Password`, `pw`, Basic).
- `POST /api/v1/remote/auth/login` with a remote user's username/password.

API tokens and existing remote sessions remain non-interactive credentials and
are deliberately **not** challenged. MFA stays off until an owner completes
enrollment, so existing clients and tests are unchanged by default.

## Challenge protocol

A correct password with MFA enabled returns HTTP 401 without a token:

```json
{
  "error": "second factor required",
  "mfaRequired": true,
  "challengeId": "mfa_...",
  "expiresAt": 1234567890000,
  "methods": ["totp", "recovery"]
}
```

The client repeats the same login with the challenge and one code:

- `/api/v1/*`: headers `X-MFA-Challenge-Id` and `X-MFA-Code`
  (or `X-MFA-Recovery-Code`).
- Remote login: JSON fields `mfaChallengeId` and `mfaCode` (or `recoveryCode`).

A successful response is the normal 200 response with the project data or remote
session token. A rejected second factor returns 401 with an explainable
`mfaChallengeStatus` such as `invalid`, `expired`, `locked` or
`too_many_attempts`. No code, password or secret is echoed.

## Delivered code

| File | Change |
|---|---|
| `data/security/MfaChallengeStore.java` | New in-memory, hashed, IP/subject-bound, single-use challenge store with 5-minute TTL and three-attempt cap. A restart invalidates pending challenges. |
| `data/security/MfaGate.java` | New shared gate: begins challenges, verifies TOTP/recovery through `MfaStore`, consumes on success, records failure attempts, and returns explainable outcomes. |
| `data/security/TotpUtil.java` | Added `stepFor()` so a consumed TOTP time step can be rejected. |
| `data/security/MfaState.java`, `MfaStore.java` | Added `lastUsedStep` replay protection; enrollment consumes its own step. Added a test-only injection point; production still uses Keystore via `SecuritySecretStore.BOX`. |
| `network/http/DataApi.java` | `authenticate()` now returns an outcome that can write an MFA challenge/denial itself. Tokens/sessions bypass the challenge. CORS preflight allows the new headers. MFA events are appended to `SecurityEventStore` with actor-safe details. |
| `network/http/RemoteApi.java` | Remote login performs the same challenge before creating a session. Rejected MFA counts toward the per-IP login counter and emits remote audit + security events. |
| `data/security/SecurityEvent.java` | Added `mfa_verified` event type. |

## Security properties

- Only a SHA-256 hash of an opaque challenge id is kept in memory; no password,
  TOTP code, recovery code or session token is stored by the challenge layer.
- A challenge is bound to one credential and one client IP. Cross-account or
  cross-IP use invalidates it.
- A consumed challenge cannot be reused; a TOTP value cannot be replayed in a
  later challenge within the same clock step.
- Recovery codes remain single-use across HTTP challenges.
- Five bad codes trigger the existing 60-second `MfaStore` lockout; three bad
  codes on one challenge invalidate that challenge.
- Biometrics were not added to the HTTP path. They remain local reauth only.

## Tests

New/updated:

- `data/security/MfaChallengeStoreTest.java` — binding, expiry, single use, cap.
- `data/security/MfaGateTest.java` — success, wrong context, replay, recovery
  reuse, expiry.
- `data/security/MfaStoreTest.java` — TOTP step replay rejection.
- `network/http/DataApiMfaTest.java` — password challenged, TOTP completion,
  invalid code, recovery reuse, token bypass.
- `network/http/RemoteApiMfaTest.java` — remote password challenge, rejected
  code, recovery reuse.

## Verification

- `compileDebugJavaWithJavac`: success.
- `testDebugUnitTest`: **530 tests, 202 host-skipped, 0 failures, 0 errors**.
- `assembleDebug`: success.
- `lintDebug`: not rerun yet for this phase; the known 16-error baseline remains
  from Phase 1. It will be included in the next full gate.

## Remaining work

Phase 2 does not migrate the plaintext admin password to Keystore storage, does
not add idle/session listing, does not persist brute-force counters across
restarts, and does not change legacy WebDAV/file/custom-route authorization.
Those are separate phases with their own tests.
