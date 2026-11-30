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
| Public website / `/status` | None |
| File API / WebDAV | `X-Auth-Password`, `?pw=`, HTTP Basic, or `Authorization: Bearer <token>` |
| `/api/v1` data/storage | Access password or bearer token with the required permission/scope |
| `/admin` HTML and assets | Admin session cookie after `POST /api/v1/admin/auth/login` |
| `/api/v1/admin/*` | Admin session cookie plus `X-CSRF-Token` on unsafe methods |
| `/api/pair` | Pairing code in the JSON body |
| `/s/<token>` share links | Unpredictable token, plus optional per-link password |
| Custom `/api/<name>` | Remote access enabled plus `X-Auth-Password`, `?pw=`, HTTP Basic, or a bearer token with `files.read`; write methods also require `files.write` |

Bearer tokens are stored only as SHA-256 hashes. File and WebDAV routes require
`files.read` or `files.write`; `/api/v1` enforces roles, permissions, project
scope, expiry and per-token rate limits.

## Public endpoints

| Method | Path | Description |
|---|---|---|
| `GET` | `/` | Hosted `files/website/index.html` or built-in page |
| `GET` | `/status` | Reachability JSON |
| `GET` | `/<asset>` | Other files under `files/website/` |

Custom `/api/<name>` endpoints are not public; they require the file-API authentication listed above.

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
| `GET` | `/api/stats` | Live server statistics |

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

Share links can be managed from the in-app **File Sharing** screen or through
the authenticated `/api/v1/admin/sharing` endpoints.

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

## Admin console

`GET /admin` serves the bundled admin single-page app. Direct nested admin routes are supported; unauthenticated requests redirect to `/admin/login`. Assets are served from `/admin/assets/*` with a strict same-origin content security policy.

The console uses `/api/v1/admin/*` endpoints for login, session metadata, route discovery, overview, users, roles, sessions, audit, settings, sharing, security, backups, ads, mail and extensions. See [Admin Panel overview](../admin/overview.md) and [Admin API reference](../admin/api-reference.md).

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


---

# Data & storage API (`/api/v1`)

## Navigation

- [Documentation index](../README.md)
- [HTTP API](http-api.md)
- [OpenAPI document](openapi.json)
- [Remote access API](remote-api.md)
- [Mail client](../features/mail.md)
- [Storage layout](../architecture/storage.md)

The local SQL + file storage platform is exposed as a versioned JSON API. This
document is the complete reference. It is self-contained; the in-app
**ApiDocsActivity** screen shows a short summary.

- **Base URL:** `http://<device-ip>:8080/api/v1`, or `https://<device-ip>:8443/api/v1` when the HTTPS listener is enabled with a trusted certificate.
- **Content type:** requests and responses are `application/json; charset=utf-8`
  unless a binary resource is streamed.
- **Errors:** `{"error":"<message>","status":<code>}` with a meaningful HTTP
  status code.
- **Ports:** HTTP is fixed at `8080` (`ServerService.PORT`); the optional HTTPS listener defaults to `8443` (`HttpsConfig`).

---

## 1. Authentication

Every endpoint under `/api/v1` requires authentication **except**
`GET /health` (public liveness probe), `OPTIONS` (CORS preflight), and
`POST /api/v1/admin/auth/login` (the browser admin console login). Admin
endpoints use the cookie session described in the admin documentation.

Two credential kinds are accepted:

### 1.1 Access password (admin)

Grants admin rights to all projects. Supply it in any one of these ways:

| Method | Example |
|---|---|
| Header | `X-Auth-Password: my-secret` |
| Query parameter | `?pw=my-secret` |
| HTTP Basic | `Authorization: Basic base64(user:my-secret)` (only the password part is checked) |

If **no password is configured** on the device, anonymous admin access is
refused — you must use a token.

### 1.2 API token (scoped)

```http
Authorization: Bearer pst_3f9c…
```

Tokens are created in the app (or via `POST /tokens` by an admin). They can be:

- **global** (access every project) or **project-scoped** (one project only);
- **read-write** or **read-only**;
- optionally granted the `admin` role for admin-only routes such as `/system` and policy/token administration.

Only the SHA-256 hash of a token is stored; the plaintext (`pst_` + 64 hex
characters) is returned **once** at creation and cannot be shown again.
Revoking a token takes effect immediately.

A project-scoped admin request cannot create projects. A read-only credential
is refused on every mutating route (including SQL write statements).

### 1.3 Failure responses

| Status | Meaning |
|---|---|
| `401 Unauthorized` | Missing/invalid credential. Adds `WWW-Authenticate: Basic realm="PhoneServer"` |
| `403 Forbidden` | Valid credential but not allowed (wrong project, read-only, non-admin) |
| `429 Too Many Requests` | Per-IP rate limit exceeded (`Retry-After: 60`) |

### 1.4 Rate limiting

Requests are limited per client IP using the configured
`api_rate_limit_per_minute` (default **240**/min; minimum 10). Exceeding it
returns `429`.

### 1.5 CORS

The allowed origins come from the app's `allowed_origins` setting (default
`*`). If set to a comma-separated list, only matching `Origin` headers receive
`Access-Control-Allow-Origin`. An empty value disables CORS headers entirely.

Preflight (`OPTIONS`) returns `204` with:

```
Access-Control-Allow-Methods: GET, POST, PUT, PATCH, DELETE, OPTIONS
Access-Control-Allow-Headers: Authorization, Content-Type, X-Auth-Password
Access-Control-Max-Age: 600
```

Credentials are never advertised via `Access-Control-Allow-Credentials`.

### 1.6 Admin console sessions

The `/api/v1/admin/*` family authenticates with the `ps_admin_session` cookie created by `POST /api/v1/admin/auth/login`. Unsafe methods must send the `ps_admin_csrf` cookie value in `X-CSRF-Token`. Bearer tokens remain valid for the rest of `/api/v1`; admin sessions are mapped to a scoped token policy derived from the signed-in admin user. See [Admin authentication](../admin/authentication.md) and the [Admin API reference](../admin/api-reference.md).

---

## 2. Endpoints

### 2.1 Health (public)

#### `GET /health`

```json
{"status":"online","apiVersion":"v1","server":"phoneserver","time":"2026-02-04T01:55:12Z"}
```

### 2.2 Index (authenticated)

#### `GET /` (i.e. `/api/v1`)

Returns the server name/version and the list of endpoint patterns.

### 2.3 Backups & configuration import/export

All endpoints below require project authz (`backups.read`/`backups.write`). Project-scoped tokens are limited to their project.

#### `GET /projects/{projectId}/backups`
Lists backup records for the project.

#### `POST /projects/{projectId}/backups`
Creates a backup. Body fields: `includeFiles`, `note`, `type` (`full`|`incremental`), `parentBackupId`, `password` (optional; encrypted backups are `.psbak` packages).

#### `POST /projects/{projectId}/backups/import?confirm=true`
Imports a raw backup archive body. Requires `confirm=true`. Optional query: `createRecoveryPoint`, `restoreDatabases`, `restoreFiles`, `restoreProjectConfig`. Header `X-Backup-Password` for encrypted archives. Validates checksum/manifest/metadata before modifying data; creates recovery point and rolls back on failure.

#### `POST /projects/{projectId}/backups/import-preview`
Previews/validates an uploaded raw backup archive without modifying production data. Header `X-Backup-Password` for encrypted archives.

#### `POST /projects/{projectId}/backups/import-validate`
Read-only validation/preview of an uploaded raw backup archive. Same behavior as preview; requires `backups.read`.

#### `GET /projects/{projectId}/backups/{backupId}`
Returns backup metadata.

#### `POST /projects/{projectId}/backups/{backupId}/preview`
Previews stored backup contents and validity. Body `{password}` for encrypted backups.

#### `POST /projects/{projectId}/backups/{backupId}/validate`
Validates stored backup checksum/archive/manifest. Body `{password}` for encrypted backups.

#### `POST /projects/{projectId}/backups/{backupId}/restore`
Restores stored backup. Body: `confirm` required, `createRecoveryPoint`, `restoreDatabases`, `restoreFiles`, `restoreProjectConfig`, `password`. Validates before apply; creates recovery point; rolls back on failure.

#### `GET /projects/{projectId}/backups/{backupId}/download`
Downloads backup archive (`.zip` or encrypted `.psbak`).

#### `DELETE /projects/{projectId}/backups/{backupId}`
Deletes a backup record/archive.

#### `POST /projects/{projectId}/backups/export-config`
Exports selected config categories. Body: `{categories:[...]}`. Redacts secrets/password hashes.

#### `POST /projects/{projectId}/backups/import-config-preview`
Validates config import body. No production data modified. Returns per-category create/update/skip/reject and issues.

#### `POST /projects/{projectId}/backups/import-config`
Applies config import. Body: `{strategy, ...categories}`. Strategies: `merge`, `create_only`, `update_only`, `replace` (selective replacement for provided categories). Validates all categories, detects duplicates/conflicts, stages import, creates recovery point, applies atomically, verifies, rolls back on any failure.

### 2.4 System (admin only)

#### `GET /system`

```json
{
  "projects": {"count": 2},
  "databases": {"count": 3, "bytes": 94208},
  "files": {"count": 12, "bytes": 5242880},
  "storage": {"usedBytes": 5337088, "freeBytes": 10737418240, "totalBytes": 32000000000},
  "uptimeMillis": 3600000,
  "apiVersion": "v1"
}
```

#### System management (`system.read` or admin)

The sub-routes under `/system` expose real device/server state and management
actions. Reads require the `system.read` permission or the admin password; every
mutation requires the admin password or an admin token. CPU is reported as
**app-process CPU only** — no system-wide CPU percentage is invented.

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/system/monitor` | Live server/resource summary, content counts and recent activity |
| `GET` | `/system/diagnostics` | Server, resource, content, security and health-check snapshot |
| `GET` | `/system/diagnostics/report` | Redacted reliability report with crash, backup and security diagnostics |
| `GET` | `/system/reliability` | Live health score, request outcomes, resource and network status |
| `GET` | `/system/crashes` | Bounded, redacted crash/startup diagnostic records |
| `GET` | `/system/security-events` | Redacted durable auth/block/rate-limit event history |
| `GET/PATCH` | `/system/automation` | Watchdog, boot start, notification and retention settings |
| `GET/PATCH` | `/system/notifications` | Notification channel availability and alert preferences |
| `GET/POST` | `/system/tasks` | List or create scheduled backup/webhook tasks |
| `GET/PATCH/DELETE` | `/system/tasks/{id}` | Inspect, update or remove a task |
| `POST` | `/system/tasks/{id}/run` | Run a task now; returns success, retry and timing state |
| `POST` | `/system/tasks/{id}/pause` | Disable a task |
| `POST` | `/system/tasks/{id}/resume` | Re-enable and reschedule a task |
| `GET` | `/system/tasks/{id}/history` | Bounded execution history |
| `GET/POST` | `/system/webhooks` | List or create webhook targets |
| `GET/PATCH/DELETE` | `/system/webhooks/{id}` | Inspect or change a webhook |
| `POST` | `/system/webhooks/{id}/test` | Deliver a test event and return the real result |
| `GET` | `/system/logs` | Unified system/access/security/webhook/task log (`source`, `level`, `search`, `limit`) |
| `GET` | `/system/maintenance` | Inspect temp files, JSON configs, backups and log size |
| `POST` | `/system/maintenance/clean` | Remove only app view-cache files; requires `{"confirm":true}` |
| `POST` | `/system/maintenance/verify-backups` | Validate recent backups for every project |
| `POST` | `/system/start` | Start the foreground server service |
| `POST` | `/system/stop` | Stop the foreground server service |
| `POST` | `/system/restart` | Stop and start the server service |

Task objects support `scheduleType: "recurring" | "once"`, `runAt` for one-time
execution, `maxAttempts`, `retryDelayMinutes`, and the same backup/webhook
actions as the in-app task editor. Webhook objects support `method`,
`headersJson`, `timeoutSeconds`, `maxAttempts` and event subscriptions. Webhook
`secret` and header values are **write-only**: responses return `hasSecret` /
`hasHeaders`, and omitting them on `PATCH` preserves the saved values.

System events, task history, webhook history and access/security logs are
sanitized before display or API output so tokens, passwords and Authorization
headers are redacted.

### 2.4 Tokens (admin only)

| Method & path | Body | Success |
|---|---|---|
| `GET /tokens` | — | `200 {"tokens":[…]}` |
| `POST /tokens` | `{"name":"ci","projectId":"<id-or-null>","canWrite":true}` | `201` (see below) |
| `DELETE /tokens/{id}` | — | `200 {"status":"ok"}` |

Token list item:

```json
{"id":"a1b2…","name":"ci","projectId":null,"canWrite":true,
 "createdAt":1759000000000,"lastUsedAt":0,"revoked":false}
```

Creation response (the only time the plaintext token is returned):

```json
{"id":"a1b2…","name":"ci","projectId":null,"canWrite":true,
 "createdAt":1759000000000,"token":"pst_…",
 "warning":"store this token now; it cannot be shown again"}
```

`name` is required (≤ 60 chars). `projectId` — when present and non-null — must
exist and scopes the token.

### 2.5 Projects

Project object:

```json
{
  "id":"9c1f…","name":"Notes","description":"",
  "fileQuotaBytes":0,"maxUploadBytes":0,
  "createdAt":1759000000000,"updatedAt":1759000000000,
  "usage":{
    "databaseCount":1,"fileCount":3,"folderCount":1,
    "fileBytes":2048,"databaseBytes":16384,"backupBytes":0
  }
}
```

(`fileQuotaBytes` `0` = unlimited; `maxUploadBytes` `0` = use the global
default of 512 MiB.)

| Method & path | Body / query | Success |
|---|---|---|
| `GET /projects` | — | `200 {"projects":[…]}`, filtered to projects the credential may see |
| `POST /projects` | `{"name":"Notes","description":"","fileQuotaBytes":0,"maxUploadBytes":0}` | `201` project object |
| `GET /projects/{id}` | — | `200` project object |
| `PATCH /projects/{id}` (or `PUT`) | any subset of the fields | `200` project object |
| `DELETE /projects/{id}` | `?confirm=<exact project name>` | `200 {"status":"ok"}` |
| `GET /projects/{id}/stats` | — | `200` stats object |
| `GET /projects/{id}/usage` | — | `200` usage object |

- `name` is required, trimmed, ≤ 60 chars, no control characters; names are
  unique (`409` on duplicate).
- Deleting requires the exact project name as confirmation (`400` otherwise).
- `stats`: `{projectId,databaseCount,fileCount,folderCount,fileBytes,databaseBytes,backupBytes}`.
- `usage`: `{projectId,fileCount,fileBytes,quotaBytes,maxUploadBytes,freeBytes,totalBytes}`.

### 2.6 Databases

Database object:

```json
{"id":"77aa…","name":"app","fileName":"app.db","sizeBytes":16384,
 "createdAt":1759000000000,"updatedAt":1759000000000}
```

| Method & path | Body / query | Success |
|---|---|---|
| `GET /projects/{id}/databases` | — | `200 {"databases":[…]} ` |
| `POST /projects/{id}/databases` | `{"name":"app"}` | `201` database object |
| `GET /projects/{id}/databases/{db}` | — | `200` database object + `tables:[…]` |
| `DELETE /projects/{id}/databases/{db}` | — | `200 {"status":"ok"}` |
| `GET /projects/{id}/databases/{db}/tables` | — | `200 {"tables":[…]} ` |
| `GET /projects/{id}/databases/{db}/tables/{table}` | — | `200` table object |
| `POST /projects/{id}/databases/{db}/query` | see 2.6.1 | `200` query result |
| `POST /projects/{id}/databases/{db}/transaction` | see 2.6.2 | `200` transaction result |
| `GET /projects/{id}/databases/{db}/export` | — | `200` SQLite file (download) |
| `POST /projects/{id}/databases/{db}/import` | raw SQLite body, `?confirm=true` | `200 {"status":"ok"}` |

- `{db}` may be the database **id or name** (name match is case-insensitive).
- Database names: `[A-Za-z0-9_][A-Za-z0-9_.-]*`, 1–64 chars; `system` and
  `sqlite` are reserved. Max 50 databases per project.
- Table summary: `{"name":…,"type":"table|view","rowCount":…}`.
- Table detail adds `columnCount`, `columns` and `indexes`:

```json
{
  "name":"notes","type":"table","rowCount":2,"columnCount":2,
  "columns":[
    {"name":"id","type":"INTEGER","notNull":false,"primaryKey":true,"default":null},
    {"name":"body","type":"TEXT","notNull":true,"primaryKey":false,"default":null}
  ],
  "indexes":[{"name":"idx_notes_body","unique":false,"columns":["body"]}]
}
```

#### 2.6.1 `POST …/{db}/query`

```json
{"sql":"SELECT * FROM notes WHERE id = ?","params":[1],"limit":100,"offset":0,"timeBudgetMs":5000}
```

- `sql` (required): a **single** statement. `SELECT`/`WITH`/`EXPLAIN`/`PRAGMA`
  are read-only; `INSERT`/`UPDATE`/`DELETE`/`REPLACE`/`CREATE`/`DROP`/`ALTER`
  are writes and need a read-write credential.
- `params` (optional): bound values, referenced with `?` (or `:name`/`@name`/
  `$name`). Never interpolate.
- `limit` (default 100, max 1000), `offset` (default 0),
  `timeBudgetMs` (default 5000, max 30000; exceeded → `408`).

Result (read):

```json
{"isSelect":true,"keyword":"select","rowsAffected":0,"truncated":false,
 "durationMs":1,"columns":["id","body"],"rows":[[1,"hello"]],"rowCount":1}
```

Result (write):

```json
{"isSelect":false,"keyword":"insert","rowsAffected":1,"truncated":false,"durationMs":0}
```

Binary SQL values are returned as `base64:<data>`. A result that hits the row
limit sets `"truncated": true`.

#### 2.6.2 `POST …/{db}/transaction`

```json
{"statements":[
  {"sql":"INSERT INTO notes(body) VALUES(?)","params":["a"]},
  {"sql":"UPDATE notes SET body=? WHERE id=?","params":["b",1]}
]}
```

Plain strings are also accepted as elements. All statements run in one
transaction; on any error the transaction is rolled back. Response is a query
result with the summed `rowsAffected`. Explicit
`BEGIN`/`COMMIT`/`ROLLBACK`/`SAVEPOINT` are rejected — this endpoint is the
transaction mechanism.

#### 2.6.3 Export / import

- `export` streams a consistent copy of the database
  (`Content-Type: application/vnd.sqlite3`), using `VACUUM INTO` where
  supported.
- `import` replaces the database. It requires `?confirm=true` and a raw
  SQLite body. The uploaded bytes are verified with `PRAGMA integrity_check`
  and the **previous file is preserved** under `backups/` as
  `<name>.db.pre-import-<timestamp>` before the swap. Invalid/empty files are
  rejected (`400`).

### 2.7 Files & folders

File object:

```json
{"id":"ff01…","projectId":"9c1f…","name":"photo.jpg","folder":"albums",
 "mimeType":"image/jpeg","sizeBytes":2048113,"checksum":"<sha256 hex>",
 "description":"","tags":"","createdAt":1759000000000,"updatedAt":1759000000000,
 "downloadPath":"/api/v1/projects/9c1f…/files/ff01…/download"}
```

| Method & path | Body / query | Success |
|---|---|---|
| `GET /projects/{id}/files` | optional `?folder=albums` | `200 {"files":[…]}` |
| `POST` / `PUT /projects/{id}/files` | see 2.7.1 | `201` file object |
| `GET /projects/{id}/files/{fileId}` | — | `200` file object |
| `PATCH` / `PUT /projects/{id}/files/{fileId}` | `{"name":"new.jpg","folder":"archive"}` | `200` file object |
| `DELETE /projects/{id}/files/{fileId}` | — | `200 {"status":"ok"}` |
| `GET /projects/{id}/files/{fileId}/download` | optional `?inline=1` | file bytes |
| `GET /projects/{id}/folders` | — | `200 {"folders":[{"id":…,"path":…,"createdAt":…}]}` |
| `POST /projects/{id}/folders` | `{"path":"albums/2026"}` | `201 {"status":"ok"}` |
| `DELETE /projects/{id}/folders` | `?path=albums/2026` | `200 {"status":"ok"}` |

Without `?folder=`, `GET …/files` lists all files in the project (across
folders). Folders must be empty (no files and no subfolders) to delete (`409`
otherwise).

#### 2.7.1 Upload

Two forms are supported.

**Raw body (recommended; streamed, for large files):**

```bash
curl -X POST "http://<ip>:8080/api/v1/projects/<pid>/files?folder=albums&name=photo.jpg&description=beach&tags=holiday" \
     -H "Authorization: Bearer pst_…" \
     -H "Content-Type: image/jpeg" \
     --data-binary @photo.jpg
```

`Content-Length` is **required** (otherwise `411`); the body is streamed off the
socket. The MIME type comes from the request `Content-Type`.

**multipart/form-data** (buffered, capped):

```bash
curl -X POST "http://<ip>:8080/api/v1/projects/<pid>/files" \
     -H "Authorization: Bearer pst_…" \
     -F "file=@photo.jpg"
```

Query parameters `folder`, `name`, `description`, `tags` are optional. The
stored file name is sanitised; the original name is kept in metadata. A SHA-256
checksum is computed while streaming.

Limits: per-file upload limit (project override or 512 MiB default) and
per-project storage quota both return `413`; the file-count limit returns `409`.
Both the declared length and the streamed byte count are checked.

#### 2.7.2 Download

- Streamed from disk with `Content-Length`, `Accept-Ranges: bytes`, and support
  for `Range: bytes=…` (`206 Partial Content`; `416` if unsatisfiable).
- Served as `attachment` by default. Add `?inline=1` (or `?inline=true`) to
  request inline rendering; this is honoured only when the MIME type is on the
  small inline-safe allow-list (images, plain text, audio, mp4/webm, PDF).

### 2.8 Backups

Backup object:

```json
{"id":"bc9f…","projectId":"9c1f…","fileName":"Notes-backup-20260204-015512.zip",
 "sizeBytes":524288,"includesFiles":true,"valid":true,"note":"",
 "createdAt":1759000000000,
 "downloadPath":"/api/v1/projects/9c1f…/backups/bc9f…/download"}
```

| Method & path | Body / query | Success |
|---|---|---|
| `GET /projects/{id}/backups` | — | `200 {"backups":[…]}` |
| `POST /projects/{id}/backups` | `{"includeFiles":true,"note":""}` | `201` backup object |
| `POST /projects/{id}/backups/import` | raw zip body, `?confirm=true` | `200 {"status":"ok"}` |
| `GET /projects/{id}/backups/{backupId}` | — | `200` backup object |
| `DELETE /projects/{id}/backups/{backupId}` | — | `200 {"status":"ok"}` |
| `POST /projects/{id}/backups/{backupId}/restore` | `{"confirm":true}` | `200 {"status":"ok"}` |
| `POST /projects/{id}/backups/{backupId}/validate` | — | `200 {"valid":true,…manifest}` |
| `GET /projects/{id}/backups/{backupId}/download` | — | `200` zip download |

- `includeFiles` defaults to `true`.
- A project keeps at most **25** backups; the oldest are pruned automatically.
- `restore` and `import` require `confirm` and replace the project's databases
  (and files when the archive includes them) only after a fully validated
  extraction. Invalid archives return `422`.

---

## 3. Status codes

| Code | When |
|---|---|
| `200 OK` | Successful read/update |
| `201 Created` | Resource created (project, database, file, backup, token) |
| `204 No Content` | CORS preflight |
| `400 Bad Request` | Invalid input, invalid JSON, missing confirmation |
| `401 Unauthorized` | Missing/invalid credential |
| `403 Forbidden` | Scope/read-only/non-admin violation, or SQL guard rejection |
| `404 Not Found` | Unknown project/database/file/backup/token/endpoint |
| `405 Method Not Allowed` | Wrong method for a known path |
| `408 Request Timeout` | Query exceeded its time budget |
| `409 Conflict` | Duplicate name, folder not empty, count limit |
| `410 Gone` | File metadata exists but content is missing on disk |
| `411 Length Required` | Streamed upload without `Content-Length` |
| `413 Payload Too Large` | Buffered body cap, upload limit, or quota exceeded |
| `422 Unprocessable Entity` | Backup archive failed validation |
| `429 Too Many Requests` | Rate limit exceeded |
| `500 Internal Server Error` | Unexpected server error |

---

## 4. Worked examples

### 4.1 Create a project, database and table, then insert and query

```bash
BASE=http://192.168.1.50:8080/api/v1
TOKEN=pst_xxxxxxxx

# 1. Create a project
PID=$(curl -s -X POST "$BASE/projects" \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"name":"Notes"}' | python3 -c 'import sys,json;print(json.load(sys.stdin)["id"])')

# 2. Create a database
curl -s -X POST "$BASE/projects/$PID/databases" \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"name":"app"}'

# 3. Create a table (DDL is a write statement)
curl -s -X POST "$BASE/projects/$PID/databases/app/query" \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"sql":"CREATE TABLE notes(id INTEGER PRIMARY KEY, body TEXT)"}'

# 4. Insert with bound parameters
curl -s -X POST "$BASE/projects/$PID/databases/app/query" \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"sql":"INSERT INTO notes(body) VALUES(?)","params":["hello world"]}'

# 5. Read it back
curl -s -X POST "$BASE/projects/$PID/databases/app/query" \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"sql":"SELECT * FROM notes WHERE body = ?","params":["hello world"]}'
```

### 4.2 A website using the API (JavaScript `fetch`)

```html
<!DOCTYPE html>
<html>
<head><meta charset="utf-8"><title>Notes</title></head>
<body>
<h1>Notes</h1>
<ul id="list"></ul>
<script>
  // A read-only, project-scoped token embedded in the page.
  const TOKEN = "pst_xxxxxxxx";
  const BASE  = "http://192.168.1.50:8080/api/v1";
  const PID   = "9c1f…";

  async function query(sql, params = []) {
    const res = await fetch(`${BASE}/projects/${PID}/databases/app/query`, {
      method: "POST",
      headers: { "Authorization": `Bearer ${TOKEN}`, "Content-Type": "application/json" },
      body: JSON.stringify({ sql, params })
    });
    if (!res.ok) throw new Error((await res.json()).error);
    return res.json();
  }

  (async () => {
    const { rows } = await query("SELECT id, body FROM notes ORDER BY id DESC LIMIT 20");
    const list = document.getElementById("list");
    for (const [id, body] of rows) {
      const li = document.createElement("li");
      li.textContent = body;
      list.appendChild(li);
    }
  })();
</script>
</body>
</html>
```

The device's CORS setting must allow the page's origin (default `*` allows
all). Embed only a **read-only** token in browser-delivered code — a
read-write token in a web page can be read by anyone who can view the page.

### 4.3 An app using the API (Kotlin/Java, HTTP)

```kotlin
val base = "http://192.168.1.50:8080/api/v1"
val token = "pst_xxxxxxxx"

// Upload a file (raw body keeps memory flat for large files)
val file = File("/sdcard/DCIM/camera/IMG_0001.jpg")
val conn = (URL("$base/projects/$pid/files?folder=albums&name=IMG_0001.jpg")
        .openConnection() as HttpURLConnection).apply {
    requestMethod = "POST"
    doOutput = true
    setRequestProperty("Authorization", "Bearer $token")
    setRequestProperty("Content-Type", "image/jpeg")
    setFixedLengthStreamingMode(file.length())   // sends Content-Length, streams
}
file.inputStream().use { input -> conn.outputStream.use { it.write(input.readBytes()) } }
println(conn.responseCode)   // 201
```

### 4.4 Backups

```bash
# Create a backup (including files)
curl -s -X POST "$BASE/projects/$PID/backups" \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"includeFiles":true,"note":"before migration"}'

# Download it
curl -s -H "Authorization: Bearer $TOKEN" \
  -o notes-backup.zip "$BASE/projects/$PID/backups/<backupId>/download"

# Validate and restore (restore replaces databases/files!)
curl -s -X POST "$BASE/projects/$PID/backups/<backupId>/validate" -H "Authorization: Bearer $TOKEN"
curl -s -X POST "$BASE/projects/$PID/backups/<backupId>/restore" \
  -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" -d '{"confirm":true}'

# Import a backup produced on another device
curl -s -X POST "$BASE/projects/$PID/backups/import?confirm=true" \
  -H "Authorization: Bearer $TOKEN" --data-binary @notes-backup.zip
```

---

## 5. Notes on the SQL workspace

- One statement per request. Use the transaction endpoint for multi-step work.
- Values must be passed via `params`; string building is not needed and the
  guard blocks dangerous constructs (`ATTACH`, `DETACH`, `load_extension`,
  `writable_schema`, selected `PRAGMA`s, explicit transactions).
- Row results are paginated (`limit`/`offset`) and time-bounded.
- This is a local-first store, **not** a hardened multi-tenant SQL service. See
  [security overview](../security/overview.md) for the current controls and
  [security audit](../security/audit.md) for the full findings and production
  requirements (notably: put it behind HTTPS/VPN for any non-LAN access).

---

## 6. Ad Network API (port 8090)

The optional ad network is a **separate origin** with its own API and auth. It is documented in full in [Ad Network Manager](../features/ad-network.md); this section is the endpoint index.

Base URL: `http://<phone-ip>:8090`. Management endpoints use `Authorization: Bearer <session-token>` from `/api/auth/login` (12-hour sessions). Public delivery has no account auth and is constrained by placement keys, site domains, signed tokens and rate limits.

### 6.1 Public delivery

| Method | Path | Behaviour |
|---|---|---|
| `GET` | `/health` | `{"status":"ok"}` |
| `GET` | `/sdk.js` | Embed script, `Cache-Control: public, max-age=3600` |
| `GET` | `/serve?p=<key>&u=<page>&l=<lang>` | JSON ad or `204` on no fill; requires `Origin`/`Referer` |
| `POST` | `/imp?t=<token>` | Viewable impression beacon, always `204` |
| `GET` | `/c?t=<token>` | Counts click then `302` to `click_url` |
| `GET` | `/media/<creativeId>` | Approved creative image |
| `GET` | `/conv?t=<token>&e=&v=&tx=` | Browser pixel conversion |
| `GET` | `/postback?t=<token>&e=&v=&tx=&sig=` | HMAC-signed server-to-server conversion |
| `OPTIONS` | public paths | CORS preflight |

### 6.2 Auth and accounts

| Method | Path | Role |
|---|---|---|
| `GET` | `/api/setup/status` | public |
| `POST` | `/api/setup` | public, phone setup code required |
| `POST` | `/api/auth/login` | public |
| `POST` | `/api/auth/signup` | public only when enabled |
| `GET` | `/api/auth/me` | any |
| `POST` | `/api/auth/logout` | any |
| `POST` | `/api/auth/password` | any |
| `GET` | `/api/meta` | any |

### 6.3 Management

| Area | Endpoints |
|---|---|
| Users (admin) | `GET|POST /api/users`, `PATCH|DELETE /api/users/:id`, `POST /api/users/:id/credit`, `POST /api/users/:id/payout` |
| Sites / placements | `GET|POST /api/sites`, `PATCH|DELETE /api/sites/:id`, `GET|POST /api/placements`, `PATCH|DELETE /api/placements/:id`, `GET /api/placements/:id/tag` |
| Campaigns | `GET|POST /api/campaigns`, `GET|PATCH /api/campaigns/:id`, `POST /api/campaigns/:id/{submit,approve,reject,pause,resume}` |
| Creatives | `GET|POST /api/creatives`, `PATCH|DELETE /api/creatives/:id`, `POST /api/creatives/:id/{image,approve,reject}` |
| Conversions | `GET /api/conversions`, `GET /api/conversions/postback-key`, `POST /api/conversions/:id/{approve,reject}` |
| Experiments | `GET|POST /api/experiments`, `GET|PATCH /api/experiments/:id`, `POST /api/experiments/:id/{start,pause,finish,winner}` |
| Payouts | `GET|POST /api/payouts`, `GET /api/payouts/:id/export` |
| Reports | `GET /api/reports/{summary,breakdown,export,geo,geo/export}`, `GET /api/billing` |
| Admin | `GET /api/admin/{overview,audit,fraud,settings,geo,summary}`, `PUT /api/admin/settings`, `POST /api/admin/geo`, `POST /api/admin/summary/send` |

Dates use `YYYY-MM-DD` UTC. Reports accept `from`, `to`, `campaign_id`, `site_id`; `/breakdown` and `/export` also accept `by` (`campaign`, `site`, `placement`, `creative`, `day`, `country`). The default range is 29 days back from `to`; the maximum is 366 days. Conversion postbacks sign `t|e|v|tx` with the per-advertiser key from `/api/conversions/postback-key`.

### 6.4 Relationship to `/api/v1`

Nothing is shared: different port, encrypted JSON data store, files, auth and rate limiter. `/api/v1` tokens and the access password do not work on port 8090, and ad sessions do not work on port 8080. Ad-network data (`adnet/adnet.json`, geo CSV and creative files) is not included in `/api/v1` project backups.

---

## 7. Mail API (`/api/v1/mail`)

The mail API connects PhoneServer to an external SMTP/IMAP provider. PhoneServer is not a public mail server. Account passwords are encrypted with the Android Keystore and are never returned in API responses. For app setup steps and provider settings, see [Email setup](../getting-started/email-setup.md).

### 7.1 Permissions

`mail.read` allows listing accounts, messages, and attachments. `mail.write` allows creating/updating/deleting accounts, testing connections, syncing, sending, saving drafts, changing read state, and deleting local message copies.

### 7.2 Endpoints

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/mail/accounts` | List accounts without passwords |
| `POST` | `/mail/accounts` | Create an account |
| `GET` | `/mail/accounts/{id}` | Get one account without the password |
| `PATCH` | `/mail/accounts/{id}` | Update an account; omit `password` to keep the saved value |
| `DELETE` | `/mail/accounts/{id}` | Delete account, cached messages, stored password, and attachment files |
| `POST` | `/mail/accounts/{id}/test` | Verify SMTP and IMAP authentication |
| `POST` | `/mail/accounts/{id}/sync` | Download up to `limit` recent INBOX messages (default 50, max 200) |
| `GET` | `/mail/accounts/{id}/messages?folder=INBOX` | List cached messages; `q` searches the local cache |
| `POST` | `/mail/accounts/{id}/send` | Send a message over SMTP and cache a local Sent copy |
| `POST` | `/mail/accounts/{id}/drafts` | Save a local draft |
| `GET` | `/mail/messages/{id}` | Full cached message with sanitized HTML |
| `POST` | `/mail/messages/{id}/read` | Set local and IMAP read state |
| `DELETE` | `/mail/messages/{id}` | Delete the local cached copy |
| `GET` | `/mail/messages/{id}/attachments/{index}` | Download a prepared attachment |

### 7.3 Account body

```json
{
  "name": "VPS mail",
  "email": "me@example.com",
  "username": "me@example.com",
  "password": "APP_PASSWORD",
  "smtpHost": "smtp.example.com",
  "smtpPort": 587,
  "smtpSecurity": "starttls",
  "imapHost": "imap.example.com",
  "imapPort": 993,
  "imapSecurity": "tls",
  "fromName": "PhoneServer",
  "sentFolder": "Sent",
  "draftsFolder": "Drafts"
}
```

`smtpSecurity` and `imapSecurity` must be `tls` or `starttls`. TLS certificate validation is never disabled. Connections are verified with real SMTP/IMAP logins when an account is created or updated; the test endpoint can recheck an existing account.

### 7.4 Send body

```json
{
  "to": "you@example.net",
  "cc": "",
  "bcc": "",
  "subject": "Hello",
  "text": "Message body",
  "attachments": [{"name":"notes.txt","contentType":"text/plain","data":"BASE64"}]
}
```

See [Mail client](../features/mail.md) for the full client/security notes.


---

# Remote access API (`/api/v1/remote`)

## Navigation

- [Documentation index](../README.md)
- [Data API](data-api.md)
- [HTTP API](http-api.md)
- [Remote access guide](../features/remote-access.md)
- [OpenAPI document](openapi.json)
- [Security overview](../security/overview.md)

This is the developer reference for the Phase 7 remote access surface. All paths
are relative to `/api/v1`; the full prefix is `/api/v1/remote`. Requests and
responses are JSON with `application/json; charset=utf-8` except binary file
downloads and uploads.

## 1. Authentication and transport

| Credential | Where it is used |
|---|---|
| `Authorization: Bearer <token>` | Login token or paired-device token. Remote sessions are resolved before normal API tokens. |
| `X-Auth-Password: <access password>` | Admin password; admin API tokens work the same way. |
| None | `/remote/auth/login`, `/remote/pairing/request` and `/remote/pairing/status` are dispatched before authentication. |

`RemoteSettings.enabled` defaults to `false`; a disabled feature returns `403`
for every remote route, including the public ones. With `requireHttps=true`
(the default), a request from a non-loopback address must have `secure=true` on
the server request or it is rejected with `403`. Loopback is always allowed.
`allowRemoteFiles` and `allowServerControl` both default to `false`.

Bearer tokens are returned once by login or by a successful pairing-status poll.
Only a SHA-256 hash is stored in `filesDir/remote/sessions.json`. A device token
is bound to its device id: it may report its own heartbeat but not another
device's.

Remote user passwords must be at least 10 characters. Usernames must be 3–32
characters from `[a-z0-9._-]`. Repeated failures lock the user account and then
the client IP.

## 2. Public endpoints

| Method | Path | Request | Response |
|---|---|---|---|
| `POST` | `/remote/auth/login` | `{"username":"viewer1","password":"at-least-10"}` | `200` `{token, expiresAt, user, warning}`; `401` bad password; `403` locked/disabled/insecure |
| `POST` | `/remote/pairing/request` | `{"code":"ABCD1234","name":"Tablet","deviceInfo":{...}}` | `200` `{requestId, status, expiresAt, pollAfterSeconds}`; `401` invalid/expired code; `403` pairing disabled |
| `POST` | `/remote/pairing/status` | `{"code":"ABCD1234"}` | `200` with `status` and, **only after approval**, `{token, deviceId, expiresAt}`; second poll has no token; `401` invalid code |

## 3. Authenticated endpoints

### Dashboard and sessions

| Method | Path | Permission | Description |
|---|---|---|---|
| `GET` | `/remote/dashboard` | `remote.dashboard` | Server state, device/user/session counts, pending pairing, storage totals, last audit time and feature flags. |
| `POST` | `/remote/auth/logout` | any valid session | Revokes the current remote session. Password callers receive `403`. |

### Pairing administration

| Method | Path | Permission | Description |
|---|---|---|---|
| `GET` | `/remote/pairing` | `remote.pairing.approve` | List pairing requests with public fields only. |
| `POST` | `/remote/pairing` | `remote.pairing.approve` | Create a code and QR payload. Body: `{"name":"Tablet"}`. Returns `201`. |
| `POST` | `/remote/pairing/{id}/approve` | `remote.pairing.approve` | Register a device and mark the request approved. |
| `POST` | `/remote/pairing/{id}/reject` | `remote.pairing.approve` | Reject a pending request. |
| `DELETE` | `/remote/pairing/{id}` | `remote.pairing.approve` | Delete/reject a request. |

### Devices

| Method | Path | Permission | Description |
|---|---|---|---|
| `GET` | `/remote/devices` | `remote.devices.read` | List devices with `online`, `status`, `metricsAvailable` and `metricsStale`. |
| `GET` | `/remote/devices/{id}` | `remote.devices.read` | Read one device. |
| `PATCH` (or `PUT`) | `/remote/devices/{id}` | `remote.devices.write` | Rename with `{"name":"..."}`. |
| `DELETE` | `/remote/devices/{id}` | `remote.devices.write` | Revoke the device and its sessions. |
| `POST` | `/remote/devices/{id}/heartbeat` | `remote.devices.read` | Apply a metrics report. A device token may only use its own id. |
| `POST` | `/remote/devices/{id}/disconnect` | `remote.devices.write` | Mark disconnected and revoke the device session. |

A heartbeat report may contain `appVersion`, `model`, `manufacturer`,
`osVersion`, `uptimeMillis`, `storageTotalBytes`, `storageFreeBytes`,
`activeConnections` and `healthStatus`. `metricsAvailable` requires a real
report; `metricsStale` becomes true after three offline thresholds. Values are
never synthesised for a device that has not reported.

### Users and roles

| Method | Path | Permission | Description |
|---|---|---|---|
| `GET` | `/remote/users` | `remote.users.read` | List users without password hashes. |
| `POST` | `/remote/users` | `remote.users.write` | Create a user (`201`). Body: `username`, `password`, `displayName`, `role`, `grantedPermissions`, `deniedPermissions`. |
| `GET` | `/remote/users/{id}` | `remote.users.read` | Read a user. |
| `PATCH` (or `PUT`) | `/remote/users/{id}` | `remote.users.write` | Update name, role, status, password or permission overrides; revokes that user's sessions. |
| `DELETE` | `/remote/users/{id}` | `remote.users.write` | Delete a user and revoke sessions. The owner account is protected. |
| `DELETE` | `/remote/users/{id}/sessions` | `remote.users.write` | Revoke all sessions of that user. |
| `GET` | `/remote/roles` | `remote.roles.read` | Role names, per-role permissions and all permission strings. |

### Audit and settings

| Method | Path | Permission | Description |
|---|---|---|---|
| `GET` | `/remote/audit?limit=200` | `remote.audit.read` | Recent sanitised audit entries; `limit` is clamped to 20–500 (default 200). |
| `GET` | `/remote/settings` | `remote.settings.read` | Current remote settings. |
| `PATCH` (or `PUT`) | `/remote/settings` | `remote.settings.write` | Apply remote settings and audit the change. |

### Server control and files

| Method | Path | Permission | Description |
|---|---|---|---|
| `POST` | `/remote/server/start` | `remote.server.control` | Start the foreground server; also requires `allowServerControl`. |
| `POST` | `/remote/server/stop` | `remote.server.control` | Stop the foreground server; also requires `allowServerControl`. |
| `POST` | `/remote/server/restart` | `remote.server.control` | Restart the foreground server; also requires `allowServerControl`. |
| `GET` | `/remote/files/list?path=` | `remote.files.read` | List a directory under the public files root. |
| `GET` | `/remote/files/download?path=&inline=1` | `remote.files.read` | Stream a file; `inline=1` only applies to inline-safe MIME types. |
| `POST` | `/remote/files/upload?path=&name=&overwrite=` | `remote.files.write` | Write the raw request body to a file; `201` with `bytesWritten`. |
| `POST` | `/remote/files/delete` | `remote.files.write` | Body `{"path":"..."}`; the storage root itself cannot be deleted. |
| `POST` | `/remote/files/rename` | `remote.files.write` | Body `{"path":"old.txt","newName":"new.txt"}`. |
| `POST` | `/remote/files/mkdir` | `remote.files.write` | Body `{"path":"parent","name":"folder"}`. |

Every file route returns `403` when `allowRemoteFiles` is false. Paths are
resolved under the public files directory; absolute paths and `..` escapes are
rejected with `400 "unsafe path"`.

## 4. RBAC permission names

| Permission string | Grants |
|---|---|
| `remote.dashboard` | Dashboard summary |
| `remote.devices.read` | Device list/detail and heartbeats |
| `remote.devices.write` | Rename, disconnect, revoke devices |
| `remote.pairing.approve` | Create, list, approve and reject pairing requests |
| `remote.users.read` | User list/detail |
| `remote.users.write` | Create, update, delete users and revoke user sessions |
| `remote.roles.read` | Role/permission catalogue |
| `remote.roles.write` | Reserved for role management |
| `remote.files.read` | File listing and download |
| `remote.files.write` | Upload, delete, rename and mkdir |
| `remote.shares.write` | Reserved for remote share operations |
| `remote.audit.read` | Remote audit log |
| `remote.settings.read` | Read remote settings |
| `remote.settings.write` | Change remote settings |
| `remote.server.control` | Start/stop/restart the server |

| Role | Permissions |
|---|---|
| `owner`, `administrator` | All permissions above |
| `manager` | dashboard, devices read, files read/write, shares write |
| `viewer` | dashboard, devices read, files read |
| `device` | dashboard, devices read, files read/write |

A user's effective permissions are role permissions plus `grantedPermissions`
minus `deniedPermissions`; a session can apply further grants and denials. The
access password and admin tokens bypass this matrix.

## 5. Pairing lifecycle

1. **Create:** `POST /remote/pairing` returns `code` and `qrPayload`
   (`phoneserver://pair?scheme=…&host=…&code=…`). The QR payload has no token or
   long-lived credential and expires with the request.
2. **Submit:** `POST /remote/pairing/request` matches the code by hash, records
   the device name/info and returns `status: pending`.
3. **Approve/reject:** the owner reviews and calls `/pairing/{id}/approve` or
   `/pairing/{id}/reject`. Approval registers a device record.
4. **Poll:** the device calls `/pairing/status`. An approved request creates a
   device session, consumes the request and returns the token **once** with
   `status: consumed`. Any later poll returns no token.
5. **Use:** the token authenticates `/remote/devices/{ownId}/heartbeat` and any
   other permission granted to the `device` role. Revoke the device to revoke
   its session.

## 6. File operations

`path` is slash-separated and relative to `ContentStore.getPublicFilesDir`.
Uploads send the file bytes as the raw body with query parameters `path`
(directory), `name` (filename) and `overwrite=true` to allow replacing an
existing file. Download sends `Content-Disposition: attachment` unless
`inline=1` and the MIME type is safe for inline display. `delete`, `rename` and
`mkdir` take JSON bodies. Names are sanitised, hidden files follow the host
setting, and uploads are capped by the server's upload limit. All operations are
written to the audit log.

## 7. Errors

| Status | Meaning |
|---|---|
| `400` | Invalid JSON, invalid username/password/pagination value, unsafe path or invalid file name. |
| `401` | Wrong remote password, invalid/expired pairing code, or unauthenticated non-remote `/api/v1` route. |
| `403` | Remote access disabled, HTTPS required, pairing/file/server control disabled, missing permission, locked account, cross-device heartbeat, or protected owner change. |
| `404` | Unknown endpoint, user, device, file or directory. |
| `405` | Method not allowed on a known route. |
| `409` | Username/device conflict, incomplete approval or consumed pairing request. |
| `413` | Upload exceeds the configured limit. |
| `429` | Per-IP or per-token rate limit exceeded. |
| `500` | Unexpected server error. |

Errors use `{"error":"<message>","status":<code>}`.

## 8. Examples

```bash
curl -X POST https://phone.example:8443/api/v1/remote/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"viewer1","password":"long-password-123"}'

curl -H 'Authorization: Bearer REMOTE_TOKEN' \
  https://phone.example:8443/api/v1/remote/dashboard

curl -X POST -H 'X-Auth-Password: ADMIN_PASSWORD' \
  -H 'Content-Type: application/json' \
  -d '{"name":"Tablet"}' \
  https://phone.example:8443/api/v1/remote/pairing

curl -X POST -H 'Authorization: Bearer DEVICE_TOKEN' \
  -H 'Content-Type: application/json' \
  -d '{"uptimeMillis":1234,"healthStatus":"ok"}' \
  https://phone.example:8443/api/v1/remote/devices/DEVICE_ID/heartbeat
```
