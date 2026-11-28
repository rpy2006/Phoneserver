# Admin Panel

PhoneServer serves a bundled browser console at `/admin`. It is part of the Android app's HTTP/HTTPS server and uses the same on-device stores as the Android UI and `/api/v1`.

Sign in with the app's access password. The console sets `ps_admin_session` (HttpOnly) and `ps_admin_csrf` cookies scoped to `/admin`; unsafe requests send the CSRF value in `X-CSRF-Token`.

Available pages: Dashboard, Server, File Manager, Sharing, API Explorer, Developer, Webhooks, Extensions, Ad Network, Mail, Security Center, Backups, AI Assistant, Automation, Users & Roles, Settings and Activity Log.

Role-based permissions filter both navigation and server-side route access. Roles are Super Admin, Administrator, Developer, Security Manager, Publisher Manager and Read-only Viewer.

All values are fetched from live endpoints. There is no separate website database, no fake analytics and no competing source of truth. The page refreshes live views every 30 seconds while visible because the server does not provide an admin WebSocket/SSE transport.

Canonical details: `docs/admin/overview.md`, `docs/admin/authentication.md`, `docs/admin/permissions.md`, `docs/admin/data-synchronization.md` and `docs/admin/api-reference.md`.
