# Admin API reference

## Navigation

- [Documentation index](../README.md)
- [Overview](overview.md)
- [Authentication](authentication.md)
- [Permissions](permissions.md)
- [Data API](../api/data-api.md)
- [OpenAPI document](../api/openapi.json)

All paths below are relative to `/api/v1`. Except where noted, requests require `ps_admin_session` and unsafe methods require `X-CSRF-Token`.

## Auth and navigation

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/admin/auth/login` | Public login; sets session and CSRF cookies |
| `POST` | `/admin/auth/logout` | Revokes session and clears cookies |
| `GET` | `/admin/session` | Current user, role, permissions and expiry |
| `GET` | `/admin/routes` | Permitted routes plus full route catalog |
| `GET` | `/admin/bootstrap` | Single initial-load response: session, routes and dashboard data |
| `GET` | `/admin/dashboard` | Dashboard refresh data in one request |
| `GET` | `/admin/website` | List files in the on-device website folder |
| `POST` | `/admin/website` | Create or replace a file (`name`, `content`) |
| `POST` | `/admin/website/import` | Import all bundled website files into on-device storage |
| `GET` | `/admin/website/file?name=...` | Read a text file for editing |
| `DELETE` | `/admin/website/file?name=...` | Delete a website file |
| `GET` | `/admin/overview` | Live dashboard summary |

## Users, roles, sessions and audit

| Method | Path | Purpose |
|---|---|---|
| `GET`, `POST` | `/admin/users` | List or create admin users |
| `GET`, `PATCH`, `PUT`, `DELETE` | `/admin/users/{id}` | Inspect, update or delete a user |
| `DELETE` | `/admin/users/{id}/sessions` | Revoke all sessions for a user |
| `GET` | `/admin/roles` | List roles and permissions |
| `GET` | `/admin/sessions` | List sessions |
| `POST` | `/admin/sessions/{id}/revoke` | Revoke one session |
| `GET` | `/admin/audit?limit=` | Read sanitized audit entries |

## Settings and integrations

| Method | Path | Purpose |
|---|---|---|
| `GET`, `PATCH` | `/admin/settings` | Server, remote and security settings |
| `GET`, `POST` | `/admin/sharing` | List or create share links |
| `GET`, `PATCH`, `PUT`, `DELETE` | `/admin/sharing/{id}` | Inspect or update a share link |
| `POST` | `/admin/sharing/{id}/rotate` | Rotate the share token |
| `GET` | `/admin/security` | Security events, blocks and settings |
| `POST` | `/admin/security/{ip}/unblock` | Remove an IP block |
| `GET` | `/admin/backups` | Backup inventory and maintenance state |
| `GET` | `/admin/ads` | Ad network status |
| `GET` | `/admin/mail` | Public mail account data |
| `GET` | `/admin/extensions` | Extensions and activity |

Feature pages also call existing endpoints such as `/system/monitor`, `/system/reliability`, `/projects`, `/tokens`, `/developer/*`, `/ai/*`, `/system/webhooks` and `/mail/accounts`. Those routes continue to enforce their normal token policies; admin sessions are mapped to a scoped `TokenPolicy` derived from the signed-in user.
