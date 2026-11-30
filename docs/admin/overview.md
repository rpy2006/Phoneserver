# Admin Panel overview

## Navigation

- [Documentation index](../README.md)
- [Architecture](architecture.md)
- [Authentication](authentication.md)
- [Data synchronization](data-synchronization.md)
- [Permissions](permissions.md)
- [Admin API reference](api-reference.md)

PhoneServer includes a bundled single-page admin console served by the Android app at `/admin`. It is part of the running PhoneServer HTTP/HTTPS server; there is no separate backend service and no external database.

The console is intended for the phone owner and delegated administrators. It reads and writes the same stores as the Android UI and `/api/v1`, so the phone remains the source of truth.

## Routes

| Route | Purpose |
|---|---|
| `/admin` | Live health, reliability, storage and security dashboard |
| `/admin/server` | Server monitor and lifecycle controls |
| `/admin/files` | Projects, folders, file upload and deletion |
| `/admin/sharing` | Share links, access history and token rotation |
| `/admin/api` | Endpoint index and API token management |
| `/admin/developer` | Developer usage and diagnostics |
| `/admin/webhooks` | Webhook configuration and test delivery |
| `/admin/extensions` | Installed extensions and activity |
| `/admin/ads` | Ad network integration status |
| `/admin/mail` | SMTP/IMAP account inventory |
| `/admin/security` | Security events, blocked IPs and protection settings |
| `/admin/backups` | Backup inventory and maintenance status |
| `/admin/ai` | AI settings, insights, history and action catalog |
| `/admin/automation` | Scheduled tasks and automation settings |
| `/admin/users` | Admin users, roles and sessions |
| `/admin/settings` | Server, remote access and security settings |
| `/admin/activity` | Administrative audit history |
| `/admin/website` | Public website files and one-tap full-site import |

Direct route loads are supported. Unauthenticated requests are redirected to `/admin/login`; authenticated users who lack the route permission receive `403`.

## User interface

- White/light default theme with forest-green accents and a complete dark theme.
- Responsive desktop, tablet and mobile layouts with a collapsible sidebar.
- Searchable navigation, notification badge, profile menu and toast feedback.
- Consistent cards, tables, forms, loading states and destructive-action confirmation.
- All displayed values come from live backend endpoints; no sample or synthetic metrics are generated.

## HTTPS deployment

The phone serves `/admin` on the normal PhoneServer HTTP/HTTPS listeners. To publish it at `https://your-domain.com/admin`, terminate TLS at a reverse proxy and forward the `/admin` path and `/api/v1` to the PhoneServer origin. Preserve cookies and the `X-CSRF-Token` header. Prefer enabling PhoneServer's HTTPS listener and the admin session `Secure` cookie flag in production.
