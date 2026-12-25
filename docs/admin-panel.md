# Admin Panel

PhoneServer includes a built-in admin panel served by the Android app at `/admin`.

## Access

- Open `http://<device-ip>:<port>/admin` (or the HTTPS URL when HTTPS is enabled).
- Sign-in requires the configured PhoneServer access password.
- If MFA is enabled for the local admin password, login requires a TOTP or recovery code.

The admin panel is a static web UI bundled in app assets. It uses server-side admin sessions and does not store the admin password in browser storage.

## Session and CSRF protection

- `POST /api/v1/admin/auth/login` verifies the admin password (and MFA when enabled), creates a server-side session, and returns session metadata.
- The session token is stored in an `HttpOnly`, `SameSite=Strict` cookie (`Secure` on HTTPS requests).
- `GET /api/v1/admin/auth/session` returns the current session state and CSRF token.
- `POST /api/v1/admin/auth/logout` revokes the current session and clears the cookie.
- State-changing admin/API requests authenticated by the admin session cookie require the `X-Admin-CSRF` header and a matching same-origin request context.

Admin sessions are separate from API tokens and remote bearer sessions.

## Current dashboard

The initial dashboard provides a real-data overview composed from existing PhoneServer services/stores:

- Server status, uptime, restart status.
- Request, error, blocked, latency, and traffic counters.
- Active clients and connection summary.
- CPU/RAM/storage/network/battery/thermal resource samples.
- Network listener/address summary.
- Security posture summary (password/MFA/remote access/token/IP-rule/event counts).
- Storage/project/file summary.
- Automation summary (scheduled tasks/webhooks).
- Recent server/security activity and basic alerts derived from real state.

Endpoint:

- `GET /api/v1/admin/overview` (requires an authenticated admin session)

## Command palette

The admin UI includes a command palette (`Ctrl+K` and a visible trigger). It only exposes implemented actions and confirms destructive actions before running them.
