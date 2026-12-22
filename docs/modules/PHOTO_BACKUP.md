# Photo Backup (Phase 1)

Incrementally copies device photos (and optionally videos) from `MediaStore` into
a PhoneServer project, deduplicating by encrypted media index and SHA-256
checksum.

## Reused foundations

- `FileStore.upload` — quota enforcement, safe names, checksum calculation,
  atomic file publish and project backup coverage.
- `FileStore.get` / `FileStore.listAll` — verify existing files and find by
  checksum.
- `ProjectStore.require` — destination project validation and project-scoped
  token access (`DataApi.requireProjectAccess`).
- `ContentStoreBridge.layout().newTempFile` — unique temp file for streaming.
- `ScheduledTask` / `ScheduledTaskRunner` — new `photo_backup` action; no
  duplicate scheduler or WorkManager dependency.
- `JsonStorage` + `SecurityPaths.restrict` — encrypted config and index.
- `NotificationHub` — `photo.backup` completion/failure alert.
- `SystemNotifier` / `SystemLogSanitizer` — redacted run status.

## Permissions

- Android 13 (API 33)+: `READ_MEDIA_IMAGES`, plus `READ_MEDIA_VIDEO` when
  `includeVideos` is enabled.
- Older Android: `READ_EXTERNAL_STORAGE` (maxSdk 32) alongside the existing
  `MANAGE_EXTERNAL_STORAGE`.
- Configurable Wi-Fi-only guard (`isWifiConnected`).

## Run flow (`PhotoBackupManager.runOnce`)

1. Validate config: enabled, valid destination project, Wi-Fi (if required),
   media permission.
2. Query `MediaStore.Images` (and `Video` when enabled), newest first, bounded
   by `maxItemsPerRun` (1–500).
3. For each candidate: skip when the index entry's size/dateModified match and
   `FileStore.get` still finds the file.
4. Stream to a unique temp file while computing SHA-256 (128 MiB per-item cap),
   delete temp in `finally`.
5. Deduplicate by index checksum and by project file checksum before calling
   `FileStore.upload`; upsert media ID → `fileId`/checksum/size/date entry into
   the bounded (≤ 20,000 entries) encrypted index.
6. Persist last run status/counters and publish a redacted notification.

## Config & storage

`<filesDir>/modules/photo-backup-config.json` and
`photo-backup-index.json` (AES-GCM encrypted JSON).

| Setting | Default | Notes |
| --- | --- | --- |
| `enabled` | `false` | Off until configured. |
| `projectId` | `""` | Required when enabled. |
| `folderPath` | `Photo Backup` | Normalized relative path. |
| `includeVideos` | `false` | Requires `READ_MEDIA_VIDEO` on API 33+. |
| `wifiOnly` | `true` | Blocks runs on cellular. |
| `maxItemsPerRun` | `50` | 1–500. |

## HTTP API (`/api/v1/modules`)

| Method | Path | Permission | Description |
| --- | --- | --- | --- |
| GET | `/api/v1/modules/photo` | `system.read` | Config, indexed count, recent 25 entries, media permission flag. |
| PATCH | `/api/v1/modules/photo` | `system.write` | Update config; validates destination project + token scope. |
| POST | `/api/v1/modules/photo/run` | `system.write` | Run one incremental backup pass. |
| DELETE | `/api/v1/modules/photo/index` | admin | Clear the media index. |

## Scheduling

Create a scheduled task via the existing Tasks UI or `/api/v1/tasks` with
`action: "photo_backup"` (requires Photo Backup to be configured and enabled).
`ScheduledTaskRunner` calls `PhotoBackupManager.runOnce` and marks the task
failed on guard errors or per-item failures.

## UI

Navigation drawer → **Modules** → **Photo Backup**: enable switch, destination
project picker, folder, per-run limit, video/Wi-Fi switches, media permission
request, status summary and "Back up now".

## Tests

`PhotoBackupStoreTest` (Robolectric): config clamping/redaction, index upsert,
checksum lookup, round-trip. `ScheduledTaskTest` covers the `photo_backup`
action; `DrawerSearchTest` covers the Modules drawer aliases.
