# Admin Panel data synchronization

## Navigation

- [Documentation index](../README.md)
- [Overview](overview.md)
- [Architecture](architecture.md)
- [Authentication](authentication.md)
- [Admin API reference](api-reference.md)

PhoneServer has one authoritative data owner: the Android app and its on-device stores. The admin console, Android screens, `/api/v1` clients and remote clients all read and mutate that same state.

## Consistency model

1. The browser calls an admin or existing `/api/v1` endpoint.
2. `SimpleHttpServer`/`DataApi` authenticates and authorizes the request.
3. The relevant app store validates and persists the change.
4. Responses return the persisted state or an action result.
5. Other clients see the change on their next read.

The console does not cache writable collections in `localStorage`, does not create background database files and does not merge divergent copies of records.

The public website follows the same rule. Its files live in the app's `website/` folder, which is also used by the in-app **Edit Website** screen. The admin Website page edits and imports that folder; bundled site assets are only a first-run template/fallback and never become a competing copy of live data.

## Refresh behavior

The backend has no admin WebSocket or Server-Sent Events transport. The console therefore refreshes dashboard, server, security and activity views every 30 seconds while the page is visible, and offers manual refresh buttons. Navigating to a page fetches fresh data.

No metric is invented for display. If an endpoint fails or a field is absent, the page shows an error, `n/a`, `never`, or `0` only when the backend explicitly reports zero.

## External services

The ad network runs on its own port (`8090`) and account store. The admin console exposes its status through `/api/v1/admin/ads` and clearly marks that integrated admin control is not available. Mail data comes from the app's encrypted mail store; PhoneServer is a mail client, not a public SMTP/IMAP server.
