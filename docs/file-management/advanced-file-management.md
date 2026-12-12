# Advanced File Management 2.0 (incremental implementation)

This document tracks the **actual implemented state** in this repository. Features are listed as implemented only when code exists and relevant checks/tests pass.

## Implemented (current)

### Recycle Bin (partial, real)
- Public files (`FilesActivity`, `/api/delete`, WebDAV delete) are moved to a JSON-backed recycle bin by default.
- Project files (`ProjectFilesActivity`, `DELETE /api/v1/projects/{id}/files/{fileId}`) are moved to recycle bin by default.
- Recycle Bin UI supports restore, delete permanently, and empty bin with confirmation.
- Restore conflict handling:
  - If destination exists, user can choose **Keep both** (restored with non-conflicting name) or **Replace** (existing file is moved to recycle bin before restore).
  - Restore never silently overwrites conflicting content.
- Permanent deletion requires explicit action (`permanent=true` for API/WebDAV query/body where supported).

Storage:
- Metadata: `files/file-management/recycle-bin.json` (encrypted atomic JSON via `JsonStorage`)
- Content: `files/file-management/trash/`

### File preview (partial, real)
- Reuses existing viewers: image, video, audio, text, PDF.
- Project Files menu includes **Preview / open**.
- Unsupported types fall back to Android open/share chooser.

### File versioning (partial, real)
- Project file overwrite snapshots the previous content/version before replacement.
- Version metadata/content stored in JSON + app-private files:
  - `files/file-management/file-versions.json`
  - `files/file-management/versions/`
- Project Files includes **Version history** screen with preview, restore, delete.
- Restore saves current content as a version before restoring selected version.

API (project files):
- `GET /api/v1/projects/{projectId}/files/{fileId}/versions`
- `GET /api/v1/projects/{projectId}/files/{fileId}/versions/{versionId}/download`
- `POST /api/v1/projects/{projectId}/files/{fileId}/versions/{versionId}/restore`
- `DELETE /api/v1/projects/{projectId}/files/{fileId}/versions/{versionId}`

### Duplicate finder (partial, real)
- Scans project files and public files.
- Groups duplicates by SHA-256 content hash.
- Shows path/location, size, copy count, and reclaimable size.
- Does **not** auto-delete files.

### Media streaming (partial)
- Public `/files/...` downloads now support HTTP Range requests (seek/partial content).
- WebDAV GET supports HTTP Range requests.
- Existing Data API download path already supports range serving.

### Background transfers / resumable uploads (partial)
- Transfer manager store/UI (`files/file-management/transfers.json`) supports background downloads with pause/resume/cancel/retry, progress/error/checksum fields.
- Download resume uses HTTP `Range` when server supports it; interrupted running/queued transfers are marked paused on service start for manual resume.
- Project file uploads from the in-app Project Files screen now record transfer status (running/completed/failed) in the transfer manager.
- Resumable project upload sessions (`/api/v1/projects/{projectId}/uploads`) support create/status/chunk/complete/cancel. Chunks require `X-Upload-Offset` (or `offset`), server verifies offsets, and completion verifies declared total and optional SHA-256 checksum before committing via normal file storage. Upload session progress/status is synced into transfer manager records.
- Public file upload API now also has resumable session endpoints (`/api/upload/session`, `/api/upload/status`, `/api/upload/chunk`, `/api/upload/complete`, `/api/upload/abort`) with verified offsets and optional SHA-256 verification before committing to the public files folder.

## Not implemented yet
- Full Step 1 polish: project-folder recycle behavior, richer document previews, complete UI integration.
- Full Step 2: public version-history UI/API, richer version metadata/diff UX.
- Step 3 completion: wire transfers into existing UI flows, resumable public uploads/WebDAV resume strategy, automatic recovery/retry policies, stronger restart/network-interruption handling, and full integrity/progress polish.
- Step 4: storage analyzer UI, indexing/search by metadata/content.
- Step 5: external storage (SD/USB OTG) browser/access, full streaming validation.
- Step 6: smart sync (two-way/one-way, conflicts, logs, pause/resume/cancel, WebDAV/SFTP providers).

## Validation
- `:app:compileDebugJavaWithJavac` passes.
- Targeted Robolectric tests pass:
  - `com.yadaventerprise.phoneserver.data.files.TrashStoreTest`
  - `com.yadaventerprise.phoneserver.data.files.FileVersionStoreTest`
