# Clipboard Sync (Phase 3)

Explicit, TTL-bounded clipboard sharing with encrypted local history.

## Reused foundations
- `ModuleSecretBox` (Keystore-backed AES-GCM / host test box) encrypts clipboard content.
- `JsonStorage.writeJsonAtomic(..., true)` + `SecurityPaths.restrict` for encrypted config/history.
- `ClipboardManager` via explicit user actions (capture/apply); no background clipboard polling.
- `NotificationHub` for redacted change notifications.
- `DataApi` auth + `ZeroTrustPipeline` + `TokenPolicy.SYSTEM_READ/WRITE`.

## Behaviour
- Disabled by default (`enabled=false`). Read/apply and capture/post can be independently disabled.
- Entries are bounded by `maxChars`, `historySize`, and `ttlSeconds`; expired entries are pruned on access.
- Stored JSON and list summaries never expose plaintext clipboard content; content is only returned by explicit `GET /clipboard/{id}` with `Cache-Control: no-store`.
- API and local capture/post/apply are rate/permission gated; clear/delete requires admin.
- No secrets or clipboard content are logged.

## HTTP API (`/api/v1/modules`)
| Method | Path | Permission | Description |
|---|---|---|---|
| GET/PATCH/POST/DELETE | `/clipboard` | `system.read`/`system.write`/admin | Config+summaries, update config, post text, clear history. |
| POST | `/clipboard/capture` | `system.write` | Capture current device clipboard (explicit). |
| GET/DELETE | `/clipboard/{id}` | `system.read`/admin | Reveal one entry (no-store) / delete one entry. |
| POST | `/clipboard/apply/{id}` | `system.write` | Apply entry to device clipboard. |

## UI
Navigation drawer -> **Modules** -> **Clipboard Sync**: enable/read/write toggles, capture/post/apply/clear, metadata history.

## Tests
`ClipboardModuleTest` (Robolectric): encrypted storage + summary redaction, TTL/history bounds, disabled-write rejection.
