# Advanced File Management 2.0 (incremental implementation)

This document tracks the **actual implemented state** in this repository. Features are listed as implemented only when code exists and relevant checks/tests pass.

## Implemented (current)

### Recycle Bin (implemented - Step 1)
- Public files and folders (`FilesActivity`, `/api/delete`, WebDAV delete) are moved to a JSON-backed recycle bin by default.
- Project files (`ProjectFilesActivity`, `DELETE /api/v1/projects/{id}/files/{fileId}`) are moved to recycle bin by default.
- Project folders (`ProjectFilesActivity`, `DELETE /api/v1/projects/{id}/folders?path=…`) are recycled recursively by default: every file in the folder and its subfolders moves to the bin, then the folder records are removed. `permanent=1` keeps an explicit recursive hard-delete path. Deleting a whole project remains an explicit, confirmed hard delete.
- A recursive folder move validates every content file first and rolls back already-moved files if a later move fails, so a folder cannot be left half-recycled by an I/O error.
- Recycle Bin UI supports restore, delete permanently, and empty bin with confirmation.
- Restored project files recreate their original folder records (`FileStore.ensureFolder`), including nested subfolders.
- Restore conflict handling:
  - If destination exists, user can choose **Keep both** (restored with non-conflicting name) or **Replace** (existing file is moved to recycle bin before restore).
  - Restore never silently overwrites conflicting content.
- Permanent deletion requires explicit action (`permanent=true` for API/WebDAV query/body where supported).

Storage:
- Metadata: `files/file-management/recycle-bin.json` (encrypted atomic JSON via `JsonStorage`)
- Content: `files/file-management/trash/`

### File preview (implemented - Step 1)
- Dedicated viewers: image, video, audio, text, PDF.
- New read-only `DocumentViewerActivity` renders:
  - **Markdown** (`.md`, `.markdown`) with headings, emphasis, lists, quotes, code and safe links.
  - **CSV/TSV** as an aligned monospaced table (quoted fields, embedded commas/newlines, row/column caps).
  - **DOCX, XLSX, PPTX, ODT/ODS/ODP, EPUB** through `DocumentTextExtractor` (pure Java, `java.util.zip`; bounded entries/bytes/text, no new dependencies).
- Preview is local-only; nothing is uploaded and no WebView is used. Unsupported or malformed documents show a safe error with an **Open with** system chooser.
- Project Files menu includes **Preview / open** and **View as text** for text-like files.
- Unsupported types fall back to Android open/share chooser.

### File versioning (implemented - Step 2)
- Project file overwrite snapshots the previous content/version before replacement; public file overwrites do the same from the Files UI and `/api/upload` (WebDAV PUT keeps the replaced file in the recycle bin instead).
- Version metadata/content stored in JSON + app-private files:
  - `files/file-management/file-versions.json`
  - `files/file-management/versions/`
- Project Files includes **Version history** with preview, restore, delete and **Compare with current**.
- Public Files exposes **Version history** from the file menu, including preview, restore, delete and a text line diff against the current file.
- Restore saves the current content as a version (`before-restore`) before writing the selected version, for both project and public files.
- Version keys are normalized relative paths, so `/docs/a.txt`, `docs/a.txt` and `docs\a.txt` address the same history.
- Retention is bounded: only the newest `FileVersionStore.MAX_VERSIONS_PER_FILE` (20) versions per file are kept; older content is pruned automatically. If a content file cannot be deleted its metadata is retained rather than lost.

API (project files):
- `GET /api/v1/projects/{projectId}/files/{fileId}/versions`
- `GET /api/v1/projects/{projectId}/files/{fileId}/versions/{versionId}/download`
- `POST /api/v1/projects/{projectId}/files/{fileId}/versions/{versionId}/restore`
- `DELETE /api/v1/projects/{projectId}/files/{fileId}/versions/{versionId}`

API (public files, file-API authentication):
- `GET /api/versions?path=<relative path>`
- `GET /api/versions/download?versionId=<id>`
- `POST /api/versions/restore` with `{"versionId":"..."}`
- `POST`/`DELETE` `/api/versions/delete` with `{"versionId":"..."}` or `?versionId=...`

### Duplicate finder (implemented - Step 1)
- Scans project files and public files.
- Groups duplicates by SHA-256 content hash.
- Themed, collapsible group list showing copy count, per-copy size, hash prefix, location and reclaimable size.
- Each copy can open its containing folder (pre-filtered) or be moved individually to the recycle bin after confirmation; the other copies stay untouched.
- Does **not** auto-delete files and never offers bulk deletion.

### Media streaming (partial)
- Public `/files/...` downloads now support HTTP Range requests (seek/partial content).
- WebDAV GET supports HTTP Range requests.
- Existing Data API download path already supports range serving.

### Background transfers / resumable uploads (implemented - Step 3)
- Transfer manager store/UI (`files/file-management/transfers.json`) supports background downloads/uploads with pause/resume/cancel/retry, persisted progress/status/error/checksum, and Transfers UI. Project Files exposes the **Transfers** screen directly in its action row.
- Downloads use HTTP `Range` when supported (`206`) and keep partial data for resume; interrupted running/queued transfers are marked paused on service start and auto-resumed.
- Project file uploads from Project Files UI are staged locally and executed as background resumable upload transfers (chunked into JSON-backed upload sessions, verified offsets, SHA-256 computed/verified before commit). Completed staged files are cleaned up.
- Resumable project upload sessions (`/api/v1/projects/{projectId}/uploads`) support create/status/chunk/complete/cancel with verified offsets and optional SHA-256 verification before commit through normal file storage.
- Public file upload API supports resumable sessions (`/api/upload/session`, `/api/upload/status`, `/api/upload/chunk`, `/api/upload/complete`, `/api/upload/abort`) with verified offsets and optional SHA-256 verification.
- WebDAV PUT supports resumable chunked uploads via `X-Upload-Offset`/`Content-Range` (offset verified; final chunk commits to target).

## Step 4 — Storage analyzer + search (implemented)
- **Storage analyzer UI** (`StorageAnalyzerActivity`) for public files and per-project storage: total file count/size, by-type breakdown (image/video/audio/document/text/other), and largest files (tap opens containing folder).
- **Project cleanup** uses existing `FileStore.detectIssues(...)` to report missing-content metadata rows and orphan content files, then offers an explicit cleanup action (remove missing metadata records / delete orphan files). Nothing is cleaned automatically.
- **Search/index** (`FileIndexStore`, JSON at `files/file-management/file-index.json`) indexes public files and project file metadata (name/path/size/modified/type) on demand. Search matches name/path metadata; optional content search is bounded to small text-like files (<= 256 KB, binary-guarded, snippet returned). No background service, no SQL migration.
- **Entry points**: `Analyze` on public Files, `Analyze` on Project Files, and `Storage analyzer` on Project Details.

## Not implemented yet
- Step 5: external storage (SD/USB OTG) browser/access, full streaming validation.
- Step 6: smart sync (two-way/one-way, conflicts, logs, pause/resume/cancel, WebDAV/SFTP providers).

## Validation
- `:app:compileDebugJavaWithJavac` and `:app:assembleDebug` pass.
- `:app:testDebugUnitTest` passes (409 tests, 0 failures, 190 skipped on this host).
- `:app:lintDebug` reports no errors in the Step 1 files; 20 pre-existing lint errors remain in unrelated notification/text-viewer/layout files.
- Pure-JVM tests added for preview rendering and type routing:
  - `DocumentTextExtractorTest` (DOCX/XLSX/PPTX/ODT/EPUB extraction, entity decoding, malformed archives)
  - `MarkdownRendererTest` (formatting, HTML escaping, safe links)
  - `CsvTableFormatterTest` (alignment, quoting, caps, TSV)
  - `FileTypeUtilsTest` (kind routing, extension handling)
- Robolectric coverage added for recursive project-folder recycle/restore:
  - `TrashStoreTest.projectFolderMovesEveryFileAndSubfolderToTrash`
  - `TrashStoreTest.projectFolderTrashRejectsMissingFolderAndHandlesEmptyFolder`
- Versioning coverage:
  - `LineDiffTest` (add/remove detection, prefix/suffix reuse, CRLF, truncation, large-input fallback)
  - `PublicFileVersionStoreTest` (path-key normalization, retention pruning, restore-snapshots-current, delete)
  - these do not use SQLite, so they run on this host as well.
- Host limitation: this build host is aarch64 Linux, where Robolectric's SQLite native runtime is unavailable, so SQLite-backed Robolectric tests (including the project version and recycle tests) are skipped locally by `DataTestSupport.assumeRobolectricRuntimeSupported()`. They compile and run on x86_64 Linux/macOS CI.
