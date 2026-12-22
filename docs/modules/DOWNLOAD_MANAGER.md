# Download Manager (Phase 1)

Validated, resumable HTTP(S) downloads built on the existing `TransferManager`,
`TransferStore` and `TransferRecord`. No duplicate download engine.

## Reused foundations

- `TransferManager` / `TransferStore` — HTTP Range resume, pause/resume/retry/
  cancel, SHA-256 checksum, single-worker queue. Extended with:
  - `addListener/removeListener` — fired on status transitions only.
  - `setDownloadGuard` — URL validation on the transfer worker right before
    connection, so DNS rebinding to loopback/metadata is rejected too.
- `ContentStore.getDownloadsDir` — existing shared PhoneServer downloads folder.
- `PathGuard` — filename and relative path containment.
- `PhoneServerApplication.onCreate` installs the guard and notification listener
  so downloads started from the UI or API share one policy.
- `NotificationHub` — completion/failure alerts via `download.status`.

## `DownloadPolicy`

- http/https only; URL ≤ 2048 chars, no control chars, no userinfo, valid port.
- Literal host blocking: `localhost`, `*.localhost`, `metadata`,
  `metadata.google.internal`, `instance-data`, loopback, link-local,
  unspecified, multicast and IPv4-mapped loopback addresses.
- `assertSafeResolve` resolves DNS on the transfer worker and rejects any
  resolved blocked address (SSRF / DNS rebinding protection).
- Safe filename via `PathGuard.sanitizeFileName`, hidden-file prefixing, ≤ 120
  chars; destination resolved under the downloads root via `PathGuard`.
- Limits: 512 MiB max download size, 20 active downloads.

## HTTP API (`/api/v1/modules`)

| Method | Path | Permission | Description |
| --- | --- | --- | --- |
| GET | `/api/v1/modules/downloads` | `system.read` | Module downloads + policy limits. |
| POST | `/api/v1/modules/downloads` | `system.write` | Enqueue `{url, name?, folder?}` → 202 with record. |
| POST | `/api/v1/modules/downloads/{id}/{pause\|resume\|retry\|cancel}` | `system.write` | Control a queued/active download. |
| DELETE | `/api/v1/modules/downloads/{id}` | admin | Cancel and remove record + file. |

Only transfers whose `localPath` is inside the module downloads root are visible
or controllable through these endpoints; existing app transfers remain under the
original `TransferManagerActivity` controls.

## UI

Navigation drawer → **Modules** → **Download Manager** opens the existing
`TransferManagerActivity`. Its "New download" dialog now uses
`DownloadManagerService.enqueue`, so URL validation, SSRF guards and completion
notifications apply to UI downloads too.

## Tests

`DownloadPolicyTest` (plain JVM): scheme/userinfo/loopback/metadata rejection,
safe filenames, destination containment, blocked address checks.
