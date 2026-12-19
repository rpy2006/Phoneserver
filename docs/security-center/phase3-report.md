# Phase 3 implementation report — sessions, idle expiry, and revocation

Date: 2026-12-19
Status: implemented, built and tested; **not committed or pushed**

## Scope

Phase 3 adds session control on top of the existing remote session store and
Phase 2 MFA enforcement:

- active-session listing for the current authenticated remote subject
- per-session revocation
- logout-all for the current subject
- immediate rejection of revoked/expired/idle sessions
- user-wide session revocation after sensitive account/device trust changes
- local Advanced Security Center UI for viewing and revoking sessions
- session token rotation endpoint (old token invalidated immediately)

This phase does **not** add a full zero-trust pipeline for file/WebDAV routes,
per-account/device abuse quotas, or persistent brute-force counters. Those
remain later phases.

## Delivered code

| File | Change |
|---|---|
| `data/remote/RemoteSession.java` | Added `isActive(now, idleTimeoutMillis)` so absolute expiry, revocation, and idle expiry are evaluated together. |
| `data/remote/RemoteSessionStore.java` | `verify(token, idleTimeout)` refreshes last-seen only on success; added `rotate()`, `revokeForSubject()`, `revokeSubjectCount()`, `revokeAll()`, and `publicJson()` (never exposes token hash). |
| `data/remote/RemoteSessionGuard.java` | New final check: a valid token is rejected when its user/device is no longer active/trusted; affected sessions are revoked and a `session_rejected` event is recorded. |
| `data/remote/RemoteSettings.java` | Added `sessionIdleMinutes` (default 30, range 5–720), serialized/applied with existing settings. |
| `network/http/DataApi.java` | Remote bearer verification now uses `RemoteSessionGuard` with configured idle timeout. Exposed `bearerToken()` for rotation. |
| `network/http/RemoteApi.java` | Added `GET /api/v1/remote/auth/sessions`, `POST /api/v1/remote/auth/sessions/revoke`, `POST /api/v1/remote/auth/sessions/logout-all`, `POST /api/v1/remote/auth/rotate`. Session actions are audited and emit security events. |
| `data/remote/RemoteAuditEntry.java` | Added `remote.auth.session_revoked` and `remote.auth.token_rotated`. |
| `data/security/SecurityEvent.java` | Added `session_rejected`, `session_revoked`, `token_rotated`. |
| `ui/remote/RemoteAccessSettingsActivity.java` + layout | Added idle-timeout setting. |
| `ui/security/ActiveSessionsActivity.java` + layout | New local session-management screen; revoke/logout-all require local reauthentication (biometric or access password fallback). |
| `ui/security/AdvancedSecurityCenterActivity.java` | Shows active session count and links to Active Sessions. |

## Security properties

- Session token hashes remain SHA-256 hashed at rest; raw tokens are only
  returned once at login/pairing/rotation.
- Revoked sessions are rejected immediately by `verify()`.
- Idle-expired sessions are rejected and are not “revived” by a later request.
- Rotation invalidates the previous token hash immediately and does not extend
  the absolute session expiry.
- Session list/revoke endpoints only operate on sessions owned by the
  authenticated subject.
- Device revoke/disconnect and user disable/delete/password-change paths continue
  to revoke subject sessions (existing behavior preserved; now also available as
  counted revocation).
- `RemoteSessionGuard` rejects sessions for suspended/revoked users and
  revoked/disconnected devices even if a stale session record exists.

## Tests

New:

- `data/remote/RemoteSessionSecurityTest.java` — idle expiry, revocation,
  revoke-all-for-subject, token rotation invalidates old token, guard rejects
  revoked user/disconnected device.
- `network/http/RemoteSessionApiTest.java` — list/revoke/logout-all own
  sessions, rotation invalidates old token, idle-expired session rejected.

Updated:

- `data/remote/RemoteModelTest.java` still passes (existing session verification
  and hashing coverage).

## Verification

- `compileDebugJavaWithJavac`: success.
- Targeted session tests: success.
- `testDebugUnitTest`: **539 tests, 205 host-skipped, 0 failures, 0 errors**.
- `assembleDebug`: success.
- `lintDebug`: **16 errors, 2422 warnings** (same error count as Phase 1/2
  baseline; first error remains `SystemNotifier.java:117 MissingPermission`).

## Remaining work

- Enforce idle timeout consistently for any future session-bearing endpoints
  added outside `DataApi`/`RemoteApi` (current remote session verification is
  centralized through `DataApi` + `RemoteSessionGuard`).
- Add device trust UI/rename/reauth flows in Advanced Security Center (current
  device management remains in existing Remote Management screens).
- Persist brute-force counters/rate-limit state across restarts; add abuse
  monitor views.
- Add explainable threat/file-access/audit-export/notification/zero-trust
  pipeline phases.
- Migrate plaintext admin password storage and close legacy custom-route auth
  gaps (`/api/*`, WebDAV, `?pw=` exposure) in dedicated phases with tests.
