# Admin Panel authentication

## Navigation

- [Documentation index](../README.md)
- [Overview](overview.md)
- [Architecture](architecture.md)
- [Permissions](permissions.md)
- [Admin API reference](api-reference.md)

## Login

An access password must be configured in the Android app before admin login is possible. The initial `admin`/`owner` Super Admin account is created from that password on first successful login.

```http
POST /api/v1/admin/auth/login
Content-Type: application/json

{"username":"admin","password":"the access password"}
```

Successful login returns session metadata and a CSRF token, and sets two cookies:

| Cookie | Scope | Purpose |
|---|---|---|
| `ps_admin_session` | `Path=/`, `HttpOnly`, `SameSite=Lax` | Hashed session token lookup value |
| `ps_admin_csrf` | `Path=/`, `SameSite=Lax` | Public CSRF value mirrored in requests |

Both cookies use `Path=/` because the console HTML is served at `/admin` while its API is served at `/api/v1/admin`. A narrower `/admin` path would prevent the browser from sending the cookies to the API. Login and logout also expire legacy `Path=/admin` cookies left by older builds.

The session cookie gets the `Secure` attribute when the request arrives over the HTTPS listener.

## CSRF

Safe methods (`GET`, `HEAD`, `OPTIONS`) only need the session cookie. Every unsafe admin request must also send the exact CSRF cookie value in `X-CSRF-Token`. A missing or mismatched header returns `403`; no session is revoked by a failed CSRF check.

```http
POST /api/v1/admin/auth/logout
Cookie: ps_admin_session=...; ps_admin_csrf=...
X-CSRF-Token: ...
```

## Sessions and lockout

- Only the SHA-256 hash of a session token is stored in `RemoteSessionStore`.
- Sessions carry the `admin.session` marker, expire according to `sessionTtlMinutes`, support revocation and are invalidated when the user is inactive or removed.
- Failed logins increment both user and per-IP counters. The client IP is locked after repeated failures; successful login clears the attempt counter.
- `POST /api/v1/admin/sessions/{id}/revoke`, `DELETE /api/v1/admin/users/{id}/sessions` and logout revoke sessions immediately.

## Audit

Login, failed login, logout, session revocation, user changes, settings changes, sharing changes and access denials are written through `RemoteAuditStore`. Audit entries contain actor, event, target, IP, details, timestamp and an allowed flag. Passwords, raw session tokens and raw API tokens are never written to the audit log.
