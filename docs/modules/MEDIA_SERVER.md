# Media Server (Phase 2)

Transcoding-free browser streaming of playable files already stored in
`FileStore`, with signed short-lived stream tickets and JSON playlists.

## Reused foundations

- `FileStore` / `ProjectStore` — file records, storage files, project scoping.
- `MimeTypes.guess` / `category` / `isInlineSafe` — browser-safe MIME allow-list
  restricted to `audio`, `video` and `images`.
- `SimpleHttpServer.serveFileWithRange` — HTTP Range streaming, no transcoding.
- `WebhookDispatcher.signHmac` / `verifySignature` — constant-time HMAC-SHA256
  ticket signing.
- `ScheduledTaskRunner` — new `media_scan` scheduled task action.
- `JsonStorage.writeJsonAtomic(..., true)` + `SecurityPaths.restrict` —
  encrypted app-private state.

## Behaviour

- `MediaServerConfig`: `enabled` (default true), `projectId` (empty = all
  projects), `maxItems` (50–5000), `maxPlaylists` (1–100), `maxHistory`
  (20–300), `ticketTtlSeconds` (60–900), and a random 256-bit `signingSecret`
  generated on first use. The secret is stored encrypted and is **never**
  returned by HTTP API responses (`publicJson()` exposes only
  `signingConfigured`).
- `MediaIndexer.scan` rebuilds the bounded, deduplicated index from `FileStore`,
  keeping only inline-safe audio/video/image MIME types.
- `MediaServerService.createTicket` signs `exp.fileId.projectId` with HMAC-SHA256.
  `verifyTicket` enforces expiry, a 15-minute maximum lifetime, signature and
  index membership before `serveFileWithRange` streams content; project access
  is checked on the authenticated API endpoints.
- `/media/stream?file=...&exp=...&sig=...` supports browser-native Range
  requests without exposing credentials in query strings. A per-IP limiter
  (240/min) and bounded redacted play history apply to stream requests.
- Playlists: up to 200 indexed file ids each, capped by `maxPlaylists`; item
  membership must reference an indexed file the caller can access.

## HTTP routes / API (`/api/v1/modules`)

| Method | Path | Permission | Description |
| --- | --- | --- | --- |
| GET | `/media/stream` | signed ticket | Range-stream an indexed file. |
| GET | `/api/v1/modules/media?limit=50` | `system.read` | Redacted config, project-filtered index, playlists, history. |
| PATCH | `/api/v1/modules/media` | `system.write` | Update policy and project scope. |
| POST | `/api/v1/modules/media/scan` | `system.write` | Rebuild index from `FileStore`. |
| POST | `/api/v1/modules/media/tickets` | `system.read` | Issue short-lived signed stream URL for `fileId`. |
| GET | `/api/v1/modules/media/stream/{fileId}` | `system.read` | Direct project-checked Range stream. |
| GET/POST | `/api/v1/modules/media/playlists` | `system.read` / `system.write` | List / create playlists. |
| PATCH/DELETE | `/api/v1/modules/media/playlists/{id}` | `system.write` / admin | Rename / delete playlist. |
| POST/DELETE | `/api/v1/modules/media/playlists/{id}/items[/{fileId}]` | `system.write` / admin | Add / remove playlist items. |
| DELETE | `/api/v1/modules/media/history` | admin | Clear play history. |

## UI

Navigation drawer → **Modules** → **Media Server**: policy form, FileStore scan,
indexed library list, playlist creation/item editing, signed URL generation,
recent stream history.

## Tests

`MediaServerModuleTest` (Robolectric): MIME filter, config clamping and secret
redaction, index entry/playlist/history round-trips, signed ticket verification
(expiry, tampering, wrong file).
