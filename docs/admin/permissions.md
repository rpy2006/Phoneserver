# Admin Panel permissions

## Navigation

- [Documentation index](../README.md)
- [Overview](overview.md)
- [Authentication](authentication.md)
- [Admin API reference](api-reference.md)

Permissions are resolved from the user's role, explicit grants and explicit denials. Denials win. Every route in `AdminCatalog` declares a required permission; the same metadata protects direct HTML route loads and filters the navigation shown after login.

| Role | Intended scope | Key restrictions |
|---|---|---|
| Super Admin | Full device and admin control | None |
| Administrator | Daily operations and users | Cannot manage roles or change elevated AI settings/actions |
| Developer | API, tokens, webhooks, extensions, files and AI | Cannot manage admin users or roles |
| Security Manager | Security, users, audit, sharing, server control | Cannot change elevated AI settings/actions |
| Publisher Manager | Ads, mail, sharing and content operations | No system control or token policy administration |
| Read-only Viewer | Read dashboards and all overview surfaces | All writes and administrative management are denied |

## Permission families

- Core: `dashboard.read`, `system.read`, `system.write`, `files.read`, `files.write`, `projects.read/write`, `databases.read/write`, `backups.read/write`.
- Publishing and communication: `ads.read/write`, `mail.read/write`, `sharing.read/write`, `analytics.read`.
- Developer: `developer.read/write`, `webhooks.read/write`, `tasks.read/write`, `tokens.manage`.
- AI: `ai.use`, `ai.actions`, `ai.settings.read`, `ai.settings.write`.
- Remote/admin: `devices.read/write`, `sync.read/write`, `admin.session`, `users.read/write`, `roles.read/write`, `settings.read/write`, `audit.read`.

A token can still be used by API clients, but the admin console itself authenticates with the cookie session and derives its policy from the signed-in user.
