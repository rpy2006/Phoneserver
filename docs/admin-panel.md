# Admin Panel

PhoneServer includes a built-in admin panel served by the Android app at `/admin`.

## Access

- Open `http://<device-ip>:<port>/admin` (or the HTTPS URL when HTTPS is enabled).
- Sign-in requires the configured PhoneServer access password.
- If MFA is enabled for the local admin password, login requires a TOTP or recovery code.

The admin panel is a static web UI bundled in app assets (`app/src/main/assets/admin/`). It uses server-side admin sessions and does not store the admin password in browser storage. `/admin` and its assets are served with `Cache-Control: no-store` so updated UI assets are never served stale from browser cache.

## Shell and navigation

- Grouped, collapsible left sidebar (`MAIN`, `MANAGEMENT`, `DEVELOPMENT`, `SYSTEM`, `SETTINGS`) with a consistent stroke-icon set and desktop collapse state saved in browser storage.
- Top bar with breadcrumbs (`PhoneServer / Admin / <Section>`), section title, global command search, theme toggle, refresh, notifications, and administrator menu.
- Hash-based routes (`#/overview`, `#/infrastructure`, …, `#/general`, `#/permissions`) support direct links and browser back/forward.
- Mobile/desktop responsive layout: a horizontal section strip and slide-out drawer on narrow screens, stacked cards, and no horizontal overflow.

## Session and CSRF protection

- `POST /api/v1/admin/auth/login` verifies the admin password (and MFA when enabled), creates a server-side session, and returns session metadata.
- The session token is stored in an `HttpOnly`, `SameSite=Strict` cookie (`Secure` on HTTPS requests).
- `GET /api/v1/admin/auth/session` returns the current session state and CSRF token.
- `POST /api/v1/admin/auth/logout` revokes the current session and clears the cookie.
- State-changing admin/API requests authenticated by the admin session cookie require the `X-Admin-CSRF` header and a matching same-origin request context.
- Admin sessions are separate from API tokens and remote bearer sessions. Active sessions can be inspected (hashed tokens and CSRF secrets are never returned) and other sessions can be revoked with `POST /api/v1/admin/security/revoke-sessions`.

## Endpoints

- `GET /api/v1/admin/overview` — real-data dashboard aggregated from existing services/stores: server status, uptime, restart state, request/error/traffic counters, resources, redacted network listeners/addresses/connections, security posture, storage, automation, recent activity, and real-state alerts.
- `GET /api/v1/admin/capabilities` — implemented sections and permission/state-filtered commands available to the current admin session.
- `GET /api/v1/admin/sections/{section}` — server-composed, redacted view payload (`cards`, `blocks`, `generatedAt`, `subtitle`) for one of the implemented sections below.
- `POST /api/v1/admin/security/scan` — runs the existing `SecurityScanner` and saves the report via `SecurityReportStore`.
- `POST /api/v1/admin/security/block-ip` — adds a block rule via `IpBlockStore` (`value` IP/CIDR, `minutes`, `reason`); loopback rules are rejected.
- `POST /api/v1/admin/security/unblock-ip` — removes an IP rule via `IpBlockStore`.
- `POST /api/v1/admin/security/revoke-sessions` — revokes all other admin browser sessions, keeping the current session valid.

All admin endpoints require a valid admin session; unsafe methods also require a valid CSRF token and same-origin context. Admin operations are recorded in `RemoteAuditStore`.

## Implemented sections

Every section is backed by real PhoneServer data and/or existing controls. No mock metrics or placeholder actions are shown.

| Section | Data sources | Implemented controls |
| --- | --- | --- |
| Overview | `ServerService`, `ServerRestartManager`, `ServerStats`, `ResourceMonitor`, `NetworkOverviewApi`, `NetworkApi`, `SecuritySettingsStore`, `MfaGate`, `IpBlockStore`, `TokenStore`, `SecurityEventStore`, `ProjectStore`, `TrashStore`, `ScheduledTaskStore`, `WebhookStore` | Start/stop/restart server, refresh |
| Infrastructure | `ServerService`, `ServerRestartManager`, `SystemDiagnostics`, `DiagnosticsCenter`, `CrashDiagnosticStore`, `HttpsConfigStore` | Start/stop/restart server, verify backups, clean temporary files |
| Storage | `ProjectStore`, `FileStore`/`TrashStore`, `ContentStore`, `ResourceMonitor`, `BackupManager` | Verify backups, clean temporary files |
| Network | `NetworkOverviewApi`, `NetworkApi`, `ConnectionMonitor`, `ConnectionHistoryStore`, `DdnsStore`, `ProxyRuleStore`, `TailscaleLinkBuilder`, `NgrokTunnelManager` | Run network diagnostics; test Tailscale reachability, set Tailscale host and create tailnet links; optional ngrok tunnel controls |
| Security | `SecurityScanner`, `SecurityReportStore`, `IpBlockStore`, `SecurityEventStore`, `SecuritySettingsStore`, `MfaGate`, `RemoteAuditStore` | Run security scan, block IP/CIDR, remove IP rule |
| Developer | `TokenStore`, `TokenPolicyStore`, `ApiUsageStore`, `WebhookStore`, `ExtensionStore` | Read-only safe projections (no secrets) |
| Automation | `ScheduledTaskStore`, `TaskHistoryStore`, `WebhookStore`, `WebhookHistoryStore`, `AutomationSettingsStore` | Read-only real execution history |
| AI Center | `AiAssistantService`, `AiSettingsStore` (safe subset), `AiActionAuditStore`, `AiActionCatalog` | Read-only insights, settings and action catalog |
| Backups | `BackupManager`, `BackupScheduleStore`, `ProjectStore` | Create project backup, verify backups |
| Applications | `ProjectStore`, `ExtensionStore`, `RemoteDeviceStore`, `RemoteUserStore`, `StatusPageStore`, `NotificationHubStore` | Read-only safe projections |
| Analytics | `DiagnosticsCenter`, `ServerStats`, `ApiUsageStore`, `AiAssistantService`, `ResourceMonitor` | Real-data local insights and reports |
| Activity | `RemoteAuditStore`, `SecurityEventStore`, `AccessLogStore`, `ServerStats`, `AdminSessionStore` | Revoke other admin sessions |
| General Settings | `ContentStore`, `ServerService`, `MfaGate` | Start/stop/restart server |
| Account and Permissions | `AdminSessionStore`, `RemoteUserStore`, `RemotePermissions`, `RemoteAuditStore` | Read-only safe projections (no secrets) |

## Redaction and data safety

- Secrets (admin password, MFA secrets, API tokens/keys, webhook secrets and header values, DDNS credentials, ngrok authtoken, AI API key, remote user password hashes, admin session token hashes and CSRF tokens) are never included in admin responses.
- IP addresses are masked in the overview, section key/value blocks, tables, connection records and audit views; free-text diagnostics and request paths are sanitized through `DiagnosticRedactor` / `SystemLogSanitizer` / `AiRedactor` before rendering. `tableBlock` and `kvRows` apply sanitization to every cell as a defense-in-depth measure.
- Delegated controls call the existing `/api/v1/*` handlers, so existing authorization, validation, rate limiting, and audit behavior remains in force.

## Command palette and live updates

The admin UI includes a command palette (`Ctrl+K` and a visible trigger). Commands come from `/api/v1/admin/capabilities`, so only implemented and currently available commands are listed, grouped by category and filtered by keyboard input. Destructive or sensitive commands require confirmation. A notifications menu in the top bar shows the live alert count and current conditions from `/api/v1/admin/overview`, with an empty state when no alerts are active.

The active view refreshes automatically while the page is visible and online (preserving typed action fields and avoiding full-screen reloads), updates capabilities after state-changing actions, and shows an offline indicator and error message when connectivity is lost.

## Verification

- `AdminApiRedactionTest` (plain JVM, runs on every host) verifies credential/IP redaction, bounded text lengths, CSRF token and same-origin validation, cookie parsing, admin-safe network/connection projections, block sanitization, and command descriptors.
- `AdminApiTest` covers login/logout session handling, CSRF enforcement on delegated and admin endpoints, unauthenticated rejection, section payloads and secret redaction, overview IP masking, capabilities state filtering, IP rule validation and removal, security scan, and admin session revocation.
