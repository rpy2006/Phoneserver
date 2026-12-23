# Notes Server (Phase 3)

Encrypted personal/team notes stored as app-private JSON (no SQL), with bounded revision history.

## Reused foundations
- `JsonStorage.writeJsonAtomic(..., true)` + `SecurityPaths.restrict` for encrypted on-disk storage.
- `ModuleSecretBox` (Android Keystore-backed AES-GCM in production; `HostSecretBox` in Robolectric) for note-body and revision-body wrapping.
- `DataApi` auth + `ZeroTrustPipeline` + `TokenPolicy.SYSTEM_READ/WRITE` for `/api/v1/modules/notes/*`.
- `NotificationHub` for redacted change notifications.
- `ProjectStore`/`DataApi.requireProjectAccess` for optional project scoping.

## Behaviour
- `NotesConfig`: `enabled`, `maxNotes` (20-1000), `maxBodyChars` (500-100000), `maxHistory` (5-100).
- Note bodies are encrypted with `ModuleSecretBox` before being stored; stored JSON never contains plaintext bodies.
- Revisions snapshot the previous encrypted body/title/tags before updates and are bounded by `maxHistory`.
- Optimistic concurrency: `PATCH /notes/{id}` accepts `revision`; mismatches return HTTP 409.
- Search matches sanitized title/tags/body in-memory for the authorized caller; API responses use `Cache-Control: no-store`.

## HTTP API (`/api/v1/modules`)
| Method | Path | Permission | Description |
|---|---|---|---|
| GET | `/notes?projectId=&q=&limit=` | `system.read` | List notes (metadata+body for authorized caller). |
| PATCH | `/notes` | `system.write` | Update notes config. |
| POST | `/notes` | `system.write` | Create note. |
| GET/PATCH/DELETE | `/notes/{id}` | `system.read`/`system.write` | Read/update/delete one note. |
| GET | `/notes/{id}/history` | `system.read` | Revision summaries for one note. |
| POST | `/notes/{id}/restore` | `system.write` | Restore a revision (creates a new revision). |
| GET/DELETE | `/notes/history` | `system.read` / admin | Global revision summaries / clear history. |

## UI
Navigation drawer -> **Modules** -> **Notes Server**: enable toggle, create/update/delete, search, revision summary list.

## Tests
`NotesModuleTest` (Robolectric): encrypted-at-rest body round trip, revision snapshot/restore, search/sanitization, revision conflict.
