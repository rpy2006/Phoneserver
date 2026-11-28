# Admin Panel architecture

## Navigation

- [Documentation index](../README.md)
- [Overview](overview.md)
- [Authentication](authentication.md)
- [Data synchronization](data-synchronization.md)
- [Permissions](permissions.md)
- [Admin API reference](api-reference.md)

The admin console uses the existing in-process Android HTTP server. No web build step, Node runtime, external API service or SQL database is added.

## Request flow

```text
Browser /admin
  -> SimpleHttpServer.serveAdmin
     -> static asset from app/src/main/assets/admin
     -> AdminAccess.sessionFromRequest
     -> AdminCatalog route permission check
     -> admin/index.html

Browser JavaScript /api/v1/admin/*
  -> DataApi.dispatch
     -> public login bypass or cookie session auth + CSRF
     -> AdminApi.handle
     -> existing app-private stores and stores shared with /api/v1
```

## Main implementation points

- `SimpleHttpServer.java`: `/admin` routing, asset delivery, direct-route redirects, route permission checks and security headers.
- `DataApi.java`: public admin login dispatch, admin cookie authentication, CSRF enforcement and shared system/token permission checks.
- `AdminApi.java`: admin endpoints for sessions, routes, overview, users, roles, audit, settings, sharing, security, backups, ads, mail and extensions.
- `AdminAccess.java`: cookies, CSRF token derivation, session lookup, permission resolution, policies and audit helpers.
- `AdminCatalog.java`: the authoritative route/permission metadata used by both the web handler and `/admin/routes`.
- `AdminRole.java`: role-to-permission mapping for the six admin roles.
- `app/src/main/assets/admin/`: bundled HTML, CSS and JavaScript SPA.

## Storage authority

Existing app stores remain authoritative:

- `RemoteUserStore`, `RemoteSessionStore` and `RemoteAuditStore` for admin identity and history.
- `ContentStore` for access credentials and core server settings.
- `TokenStore`, `ShareStore`, `IpBlockStore`, `SecurityEventStore` and backup/system stores for feature data.
- `ProjectStore`, `FileStore` and `DatabaseManager` for projects, files and databases.

The browser holds only the session cookie, its public CSRF cookie and transient UI state. It never writes a competing copy of server data.

## Security headers

Admin HTML responses set `Cache-Control: no-store`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer` and a strict same-origin content security policy.
