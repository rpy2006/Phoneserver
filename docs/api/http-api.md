# PhoneServer HTTP API

## Navigation

- [Documentation index](../README.md)
- [Data API](data-api.md)
- [Configuration](../getting-started/configuration.md)
- [Security overview](../security/overview.md)

Base URLs:

- HTTP: `http://<device-ip>:8080`
- HTTPS: `https://<device-ip>:8443` with a public origin or CA-signed certificate (port configurable); local links stay on HTTP when only the generated self-signed certificate is available

HTTPS runs alongside HTTP. The server does not automatically redirect HTTP to
HTTPS, and the optional ad network has its own server on `:8090`. A configured
public/tunnel URL must be an HTTPS origin (`https://host[:port]`) with no path;
share links are served at `/s/<token>`. Browsers reject the generated
self-signed certificate, so local share links use HTTP unless a public origin or
CA-signed certificate is configured.

## Authentication

| Route group | Accepted credentials |
|---|---|
| Public website / `/status` / `/status/page` (when enabled) | None |
| Hosted sites `/sites/<slug>/...` | Depends on site visibility (public/password/private) |
| Media stream `/media/stream?ticket=...` | Signed short-lived ticket (no password/token) |
| File API / WebDAV | `X-Auth-Password`, HTTP Basic, or `Authorization: Bearer <token>` (legacy `?pw=` requires explicit opt-in) |
| `/api/v1` data/storage | Admin access password (when configured) or `Authorization: Bearer <token>` with required permission/scope. Remote session bearer tokens are accepted for `/api/v1/remote/*`. |
| `/api/v1/network/*` | Admin credential or token with `system.read`; diagnostics requires admin. Non-loopback callers must use HTTPS when remote management requires HTTPS. |
| `/api/pair` | Pairing code in JSON body (one-time; rate-limited) |
| `/s/<token>` share links | Unpredictable token, plus optional per-link password |
| Custom `/api/<name>` | Remote access enabled plus `X-Auth-Password`, `?pw=` (if enabled), HTTP Basic, or a bearer token with `files.read`; write methods also require `files.write` |

Bearer API tokens are stored only as SHA-256 hashes. File and WebDAV routes
require `files.read` or `files.write`. `/api/v1` enforces roles, permissions,
project scope, expiry and per-token rate/quota/concurrency limits. If no access
password is configured, password-admin access to `/api/v1` is not available and
a token/admin credential must be used as implemented.

## Public / conditionally public endpoints

| Method | Path | Description |
|---|---|---|
| `GET` | `/` | Hosted website/default site (if configured) or built-in page |
| `GET` | `/status` | Reachability JSON |
| `GET` | `/status/page` | Public status page HTML when Status Page module is enabled/public; otherwise 404 |
| `GET` | `/sites/<slug>/<asset>` | Hosted website content (visibility depends on site config) |
| `GET` | `/media/stream?ticket=...` | Signed media stream (ticket-validated) |
| `GET` | `/<asset>` | Other files under `files/website/` |

Custom `/api/<name>` endpoints are not public; they require remote access enabled plus file-API authentication.

## Advanced Networking API

The authenticated `/api/v1/network/*` routes expose read-only state and a
bounded admin-only diagnostics runner. They use the existing `DataApi`
authentication, per-IP/per-token rate limits, quotas and concurrency limits;
there is no second listener or `/admin` site.

| Method | Path | Authorization | Description |
|---|---|---|---|
| `GET` | `/api/v1/network/overview` | admin or `system.read` | Listener state, local/private/configured public addresses, TLS certificate fingerprint and remote-access switches. |
| `GET` | `/api/v1/network/connections` | admin or `system.read` | PhoneServer-only active/recent connection records and aggregate counters. |
| `GET` | `/api/v1/network/history?limit=N` | admin or `system.read` | Up to `N` bounded aggregate snapshots (`1..120`, default `60`). |
| `GET` | `/api/v1/network/ddns` | admin or `system.read` | Credential-masked DDNS status, last IP, last success/error and timestamps. |
| `GET` | `/api/v1/network/proxy` | admin or `system.read` | Reverse-proxy enabled flag and host-based rules. |
| `POST` | `/api/v1/network/diagnostics` | admin | Bounded DNS/ping/port/HTTP/connectivity checks with real timings and errors. |

Single-check diagnostics use `{"type":"dns|ping|port|http|connectivity",
"target":"...", "port":8080, "httpUrl":"..."}`; `{"type":"all"}` runs the
standard set. Connection checks accept loopback/private IP literals only, do
not follow redirects and do not bypass TLS validation. See the full
[Advanced Networking API reference](../advanced-networking/api-reference.md).

## Files and statistics

| Method | Path | Description |
|---|---|---|
| `GET` | `/files` | HTML index of shared files |
| `GET` | `/files/<path>` | Download a shared file |
| `GET` | `/api/browse?path=` | JSON folder listing |
| `POST` | `/api/mkdir` | Create a folder |
| `POST` | `/api/delete` | Delete a file/folder recursively |
| `POST` | `/api/rename` | Rename a file/folder |
| `POST` | `/api/upload?path=` | Multipart upload, field `file` |
| `POST` | `/api/upload/session` | Create resumable/chunked upload session |
| `GET` | `/api/upload/status` | Query resumable upload status |
| `POST`/`PUT` | `/api/upload/chunk` | Upload a chunk |
| `POST` | `/api/upload/complete` | Complete resumable upload |
| `POST` | `/api/upload/abort` | Abort resumable upload |
| `GET` | `/api/versions?path=` | List stored versions of a public file |
| `GET` | `/api/versions/download?versionId=` | Download one stored version (supports `Range`) |
| `POST` | `/api/versions/restore` | Restore a public version (`{"versionId":"..."}`); current content is snapshotted first |
| `POST`/`DELETE` | `/api/versions/delete` | Permanently delete one stored version |
| `GET` | `/api/stats` | Live server statistics |

Version responses expose `id`, `name`, `path`, `sizeBytes`, `mimeType`, `checksum`,
`createdAt`, `reason` and a `downloadPath`. Only public-file versions are served
here; project-file versions use the `/api/v1/projects/...` endpoints. Reads need
file-read permission, restore/delete need file-write permission.

## Secure pairing

`POST /api/pair`

```json
{"code":"ABCD-EFGH","deviceName":"Pixel"}
```

Response:

```json
{
  "token": "pst_...",
  "tokenId": "...",
  "role": "editor",
  "expiresAt": 1760000000000,
  "serverName": "PhoneServer",
  "baseUrl": "https://192.168.1.20:8443",
  "fingerprint": "AA:BB:..."
}
```

Pairing codes are one-time, hashed at rest, limited to eight attempts, expire
after ten minutes, and `/api/pair` is limited to 12 requests per minute per IP.
The issued editor token expires after 30 days and has a 240 request/minute
policy.

## WebDAV

WebDAV is available at `/dav/` when **Allow remote file access** is enabled.
It is rooted at the shared files folder.

Supported methods: `OPTIONS`, `PROPFIND` (Depth 0/1), `GET`, `HEAD`, `PUT`,
`DELETE`, `MKCOL`, `MOVE`, `COPY`. `PUT` is streamed and capped by the global
upload limit. `LOCK`, `UNLOCK` and `PROPPATCH` return `405`.

## Expiring share links (`/s/`)

Share links are managed from the in-app **File Sharing** screen. There is no
`/api/v1/admin/sharing` HTTP endpoint on the main server.

A share URL is `/s/<token>`, where `<token>` is `pss_` followed by 64 lowercase
hex characters. The server stores only the SHA-256 hash of the token and returns
the raw URL once when the link is created or rotated.

| Method | Path | Description |
|---|---|---|
| `GET` | `/s/<token>` | File landing page or folder listing |
| `GET` | `/s/<token>/view[/<path>]` | Safe inline preview or folder listing |
| `GET` | `/s/<token>/download[/<path>]` | Download a file when permission/limit allow |
| `POST` | `/s/<token>[/<action>[/<path>]]` | Password unlock form |

A password-protected link returns `401` with an HTML form until unlocked.
Submitting the correct password returns `303` with a `ps_share` cookie
(`HttpOnly`, `SameSite=Lax`, 30-minute lifetime, `Secure` on HTTPS). Sessions are invalidated when the link is rotated, its password changes, or it is revoked/deleted.

| Status | Meaning |
|---|---|
| `200` | Page, preview or download |
| `303` | Password accepted; redirect to the requested path |
| `401` | Password required or incorrect |
| `403` | Downloads disabled for this link |
| `404` | Invalid token/path or missing file |
| `405` | Method not supported |
| `410` | Revoked/expired link or download limit reached |
| `429` | Share request or password-attempt rate limit |

All checks are enforced server-side per request: expiry, revocation, permission,
download limit, password hash and path containment. Share responses use
`Cache-Control: no-store`, CSP, `nosniff` and `Referrer-Policy: no-referrer`.
HTML/SVG files are never rendered inline. When HTTPS is off, pages display an
explicit “not encrypted” warning and never claim the connection is secure.

## `/api/v1` data and storage API

The versioned API provides projects, SQLite databases, files, backups, tokens,
statistics and operations. It uses bearer tokens or the access password and
enforces project ownership, permissions and token policy.

| Area | Example endpoints |
|---|---|
| Projects | `GET/POST /api/v1/projects`, `GET/PATCH/DELETE /api/v1/projects/{id}` |
| Databases | `GET/POST /api/v1/projects/{id}/databases`, `POST .../query`, `POST .../execute` |
| Files | `GET/POST /api/v1/projects/{id}/files`, `GET .../files/{fileId}/content` |
| Backups | `GET/POST /api/v1/projects/{id}/backups`, restore/import/download |
| Tokens | `GET/POST /api/v1/tokens`, `PATCH/DELETE /api/v1/tokens/{id}` |
| Stats | `GET /api/v1/stats`, `GET /api/v1/operations` |
| System management | `GET /api/v1/system/monitor`, `/diagnostics`, `/diagnostics/report`, `/reliability`, `/crashes`, `/security-events`, `/logs`, `/maintenance`; `PATCH /api/v1/system/automation`; `GET/POST/DELETE /api/v1/system/tasks`, `/webhooks`; `POST /api/v1/system/start\|stop\|restart` |

System-management reads require `system.read`; mutations require the admin
password or an admin token. See [Data API](data-api.md#system-management-systemread-or-admin)
for the endpoint contract, webhook secret handling and maintenance confirmation.

Errors use a JSON object with an `error` string and, for the versioned API, an
HTTP status matching the failure.

## Ad network API

The ad network is a separate origin on `:8090` with its own encrypted JSON data
store, accounts and bearer sessions. See [Ad Network Manager](../features/ad-network.md) for the
full reference.

| Area | Endpoints |
|---|---|
| Public | `GET /health`, `/sdk.js`, `/serve`, `/c`, `/media/<id>`, `/conv`, `/postback`; `POST /imp` |
| Auth | `GET /api/setup/status`, `GET /api/meta`, `POST /api/setup`, `/api/auth/login`, `/api/auth/signup`, `/api/auth/logout`, `/api/auth/password` |
| Users | `GET|POST /api/users`, `PATCH|DELETE /api/users/:id`, `POST /api/users/:id/credit`, `/api/users/:id/payout` |
| Sites / placements | `GET|POST /api/sites`, `PATCH|DELETE /api/sites/:id`, `GET|POST /api/placements`, `PATCH|DELETE /api/placements/:id`, `GET /api/placements/:id/tag` |
| Campaigns / creatives | `GET|POST /api/campaigns`, `GET|PATCH /api/campaigns/:id`, lifecycle actions, `GET|POST /api/creatives`, `PATCH|DELETE /api/creatives/:id`, image/review actions |
| Conversions | `GET /api/conversions`, `GET /api/conversions/postback-key`, `POST /api/conversions/:id/approve|reject` |
| Experiments | `GET|POST /api/experiments`, `GET|PATCH /api/experiments/:id`, `POST …/:id/start|pause|finish|winner` |
| Payouts | `GET|POST /api/payouts`, `GET /api/payouts/:id/export` |
| Reports | `GET /api/reports/summary`, `/breakdown`, `/export`, `/geo`, `/geo/export`, `GET /api/billing` |
| Admin | `GET /api/admin/overview`, `/fraud`, `/geo`, `/summary`, `GET|PUT /api/admin/settings`, `POST /api/admin/geo`, `POST /api/admin/summary/send` |

Postbacks sign `t|e|v|tx` as lowercase hex HMAC-SHA256 with the advertiser's
per-account key from `/api/conversions/postback-key`. Geo uploads are CSV
(`start,end,CC` or `CIDR,CC`) and capped at 12 MiB. SMTP passwords are
write-only; `GET /api/admin/settings` reports `smtp_password_set` instead.
