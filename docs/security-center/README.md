# Advanced Security Center

Status: **Phases 1–9 implemented and verified**; remaining ASC polish and final manual checks are pending.

The Advanced Security Center is built inside the existing PhoneServer app and
HTTP server. It does not add a second authentication system, a second HTTP
server, SQL, Jetpack Compose, or an admin website. Existing token policies,
remote sessions, pairing, intrusion detection, IP rules, access logs and
encrypted JSON storage remain the source of truth.

## Navigation

- [Documentation index](../README.md)
- [Existing security overview](../security/overview.md)
- [Existing security audit](../security/audit.md)
- [Endpoint authorization matrix](../security/phase9-endpoint-authorization-matrix.md)
- [Phase 1 audit](phase1-audit.md)
- [Phase 1 implementation report](phase1-report.md)
- [Phase 2 implementation report](phase2-report.md)
- [Phase 3 implementation report](phase3-report.md)
- [Phase 4 implementation report](phase4-report.md)
- [Phase 5 implementation report](phase5-report.md)
- [Phase 6 implementation report](phase6-report.md)
- [Phase 7 implementation report](phase7-report.md)
- [Phase 8 implementation report](phase8-report.md)
- [Phase 9 implementation report](phase9-report.md)

## Section status

| Section | Status | Notes |
|---|---|---|
| Security Overview | Delivered (Phase 1) | MFA state, biometric availability, 7-day real event count |
| Two-Factor Authentication | Delivered (Phases 1–2) | TOTP enrollment, QR, verification, single-use recovery codes; enforced on interactive `/api/v1` password and remote login |
| Biometric Authentication | Delivered (Phase 1) | Local reauth for sensitive local actions; password fallback |
| Active Sessions | Delivered (Phase 3) | List/revoke/logout-all remote sessions, idle + absolute expiry, token rotation, revoked-identity guard |
| Trusted Devices | Delivered (Phase 5) | Shared approval/revocation service, local pairing registers devices, reauth for reauthorize/revoke |
| IP Blocking | Reuses existing | Existing `IpBlockStore` and `BlockedIpsActivity`; no new rules engine |
| Threat Detection | Delivered (Phase 7) | Persistent failure streaks, explainable events and auto-block reasons |
| API Abuse Monitor | Partial (Phase 7) | Persistent abuse counters surfaced in Threat Monitor; per-token API usage remains in the existing Developer section |
| File Access Logs | Delivered (Phase 8) | Entries carry file/op/result/reason; file routes audited on every request |
| Security Notifications | Delivered (Phase 7) | `SystemNotifier.securityEvent` follows the existing alert policy and device notification setting |
| Encrypted Configuration | Partial (Phases 1, 4, 6) | MFA secrets, the access password and webhook HMAC secrets use Keystore ciphertext; legacy `.key` stores remain |
| Audit Reports | Delivered (Phase 8) | Deny-by-default redaction, app-private redacted JSON reports |
| Zero-Trust Policies | Delivered (Phase 9) | `ZeroTrustPipeline` pre-flight gate for sensitive surfaces + privilege-graph fixes (SQL query write, token/admin escalation, remote role grants, blank-owner mail, upload preallocation size) |

## Entry points

- Drawer: **Advanced Security Center** (`nav_drawer_advanced_security`).
- Existing Security Center: **Advanced** button in the header.
- Activities: `AdvancedSecurityCenterActivity`, `TwoFactorAuthActivity`,
  `ThreatMonitorActivity`, `AuditReportsActivity`.

## Important scope note

MFA is now enforced after a correct interactive password on `/api/v1` and
remote login (Phase 2). API tokens and remote sessions remain non-interactive
and are not challenged. BiometricPrompt is a local reauthentication gate only
and never replaces server-side authentication or authorization.

The access password is stored as Keystore ciphertext, and the legacy `?pw=`
query transport is disabled unless explicitly enabled (Phase 4).
