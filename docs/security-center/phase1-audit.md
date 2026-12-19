# Phase 1 security audit

Date: 2026-12-18
Scope: `app/src/main/java`, manifest, Gradle, resources and tests in
`/tmp/Phoneserver`. Method: three parallel source-level audits
(authentication/sessions, audit/logs/storage, API/UI wiring), then manual
verification of the cited files. No claim of penetration testing or live
external verification is made.

## Correction about concurrent edits

The authentication audit observed TOTP/MFA classes (`TotpUtil`, `RecoveryCodes`,
`MfaStore`, `MfaState`, `SecuritySecretStore`) and described them as a dormant
pre-existing subsystem. That was an artifact of the audit running while Phase 1
was writing those files. **They were added by this work**; before Phase 1 the
repository had no TOTP, recovery code, biometric, Keystore-backed MFA store, or
MFA enforcement. No pre-existing MFA code was discovered or removed.

## 1. Authentication and sessions (reusable infrastructure)

| Concern | Existing class | Finding |
|---|---|---|
| API tokens | `security/TokenUtil.java`, `data/tokens/TokenStore.java` | `pst_` + 256-bit random tokens; only SHA-256 hashes stored; revoke/suspend/regenerate/expiry exist. |
| Token RBAC | `data/security/TokenPolicy.java`, `TokenPolicyStore.java` | Three roles, 33 permissions, project scope, expiry and per-token rate limit. |
| Remote users/sessions | `data/remote/RemoteUser.java`, `RemoteSession.java`, `RemoteSessionStore.java` | PBKDF2 password hashing, hashed one-time bearer sessions, device revocation clears sessions. No idle timeout: `RemoteSession.isActive()` checks only revocation and absolute expiry. |
| Pairing | `network/pairing/PairingApi.java`, `PairingStore.java` | One-time hashed codes, 8-attempt limit, rate limiting, HTTPS fingerprint pinning. |
| Password storage | `data/storage/ContentStore.java` | Admin password in `SharedPreferences` (plaintext at rest, app-private only). |
| MFA/biometrics | none before Phase 1 | No TOTP, recovery codes, BiometricPrompt or device-credential gate existed. |
| Brute force | `IntrusionDetector.java`, `RemoteApi.LoginAttempts` | Thresholds work but counters are process-local; a restart clears lockouts. |

### Ranked gaps

1. **P0** — No second factor anywhere: `/api/v1` password auth, remote login and
   pairing were all single-factor.
2. **P0** — Plaintext admin password in preferences; extracting one app-private
   file yields full admin capability.
3. **P1** — Legacy Basic auth parses only the password after the colon and
   ignores the stored username (`SimpleHttpServer.java:605-616`).
4. **P1** — Empty password permits anonymous legacy/file access
   (`SimpleHttpServer.java:584-586`), while `/api/v1` correctly refuses
   anonymous admin access (`DataApi.java:299-305`).
5. **P1** — No idle timeout for local/remote sessions; no biometric local reauth.
6. **P2** — Brute-force state is in-memory only.
7. **P2** — Credentials accepted via `?pw=` query strings (leak into history and logs).

## 2. Audit logs, detection and storage

Reusable: `SecurityEvent`/`SecurityEventStore` (bounded JSONL),
`AccessLogEntry`/`AccessLogStore`, `IntrusionDetector`, `IpBlockStore`,
`RemoteAuditEntry`/`RemoteAuditStore` (actor/subject/op/allowed),
`ShareAccessEvent`/`ShareAccessLogStore`, `SystemNotifier`, `WebhookDispatcher`,
`DiagnosticRedactor`, `CsvTableFormatter`, `JsonStorage`.

| Gap | Evidence | Impact |
|---|---|---|
| Detection is not explainable | `SecurityEvent` has only type/severity/ip/method/path/detail; `isSuspiciousPath` returns a boolean and discards the matched rule | Cannot answer "why was this blocked?" |
| Sub-threshold failures vanish | `IntrusionDetector` records events only after threshold | No forensic trail for early attempts |
| No unified file-access tuple | `AccessLogEntry` has no `file`, `op`, `result`; remote audit covers only `/api/v1/remote/*` | Cannot audit file access with actor + object + outcome consistently |
| Inconsistent redaction | `SystemLogSanitizer` used in `/system/logs`; only `/system/security-events` uses `DiagnosticRedactor` | Full IPs/paths can reach `SYSTEM_READ` tokens |
| No security notifications | `SystemNotifier` is never called from detection code; only webhooks fire | No local alert when alerts are enabled |
| Webhook HMAC secret lost on restart | `WebhookStore.persist` writes `config.toJson()` which omits `secret`; reload sets it empty | Signing/verification silently stops after restart |
| Backups include sensitive logs | Empty `data_extraction_rules.xml`; JSONL logs are unencrypted | Extraction or cloud backup reveals IPs/paths |
| Colocated encryption key | `JsonStorage` stores raw AES key in `.key` beside `ENC:` data | Not protection against root/backup extraction |

## 3. API and UI wiring

- There is **no centralized zero-trust pipeline**. `SimpleHttpServer` handles
  blocked IPs, suspicious paths and legacy file auth; `DataApi` has its own
  auth/rate/quota/project-scope pipeline; `RemoteApi` adds transport rules and
  session permissions; WebDAV, share links and pairing each have bespoke checks.
- Legacy custom `/api/*` endpoints are gated only by remote-access plus file
  read/write permission, with no token scope or resource policy.
- Security management over HTTP is incomplete: `/system/security-events` and
  `/system/logs` read data, but there are no endpoints for IP rules, access-log
  query/export or security settings.
- UI: `Theme.PhoneServer.Home`, `@color/home_*`, `bg_home_card`,
  `bg_home_icon_circle`, chevron rows and `SecurityCenterActivity` are the
  reusable patterns. Drawer wiring is `nav_drawer_menu.xml` →
  `MainActivity.drawerNavIdToIntent()` → `DrawerSearch.aliasesFor()`.
- No dark-mode-specific resources exist; current theme is light forest green
  only.

## 4. What Phase 1 does and does not change

Phase 1 adds the MFA foundation, local enrollment UI and biometric/password
reauthentication gate. It deliberately **does not** yet change existing
password storage, legacy Basic auth, empty-password policy, session idle
expiry, request routing, or any HTTP authorization decision. Those remain
documented gaps to be fixed in subsequent phases with tests.
