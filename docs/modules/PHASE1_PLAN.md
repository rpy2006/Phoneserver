# New Modules Expansion — Audit & Phase 1 Plan

Status: Phases 1-3 implemented (Phase 3 verification pending final full run). Phases 1-2 were verified; no commit/push without approval.
Verification: Phase 1 passed `compileDebugJavaWithJavac`,
`compileDebugUnitTestJavaWithJavac`, `testDebugUnitTest` (680 tests, 237
env-skipped DB suites, 0 failures/errors), `lintDebug` (0 errors),
`assembleDebug` (APK SHA-256 `7e6d8a3178fca05062e4ff47cd96f5c65c2e4d6f0fc4a7335f6202cb713e37d0`).
Phase 2 passed the same full command (695 tests, 237 env-skipped DB suites,
0 failures/errors, lint 0 errors; debug APK SHA-256
`2de83abd709537e54771808bc7564317497154e2c2ed4adbb2abc3ebe2c14d5e`).
Phase 3 adds Notes Server, Password Vault, and Clipboard Sync (verification run below).
Per-module docs are in `docs/modules/`.
Scope: 12 requested modules, delivered in four phases. Phase 1 = Photo Backup,
Download Manager, Notification Hub, Status Page. Phase 2 = Automation Hub,
Website Hosting, Media Server. Backup & Disaster Recovery 2.0 Phase 2 remains
blocked until DB-backed backup suites run on a supported host.

## 1. Repository audit: existing functionality and overlaps

| Requested module | Existing reusable foundation | Overlap / gap |
| --- | --- | --- |
| Photo Backup | `FileStore` (quota, checksum, safe names), `ProjectStore`, `BackupManager` (project backups), `BackupScheduler`/`ScheduledTaskRunner` (AlarmManager scheduling), `SystemNotifier` | No device photo enumerator, incremental index, or photo-backup configuration. |
| Download Manager | `TransferManager` + `TransferStore` + `TransferRecord` (HTTP range resume, pause/cancel/retry, SHA-256), `TransferManagerActivity`, `StorageLayout.newTempFile` | Download engine is UI-only; no validated API, URL/SSRF policy, module destination, or completion notifications. |
| Notification Hub | `SystemNotifier` (channels + permission guard), `AutomationSettingsStore`, `WebhookDispatcher` (signature, retries, HMAC), `WebhookStore`, `SystemEventStore` | Local notifications, webhooks and system events are independent; no unified publish API, severity policy, or bounded delivery history. |
| Status Page | `/status` (minimal JSON liveness), `/api/v1/system/monitor`, `DiagnosticsCenter`, `SystemDiagnostics`, `ServerStats`, `ResourceHistoryStore`, `ZeroTrustPipeline` | No historical status samples, incident log, or human-readable forest-green status page. |
| Phase 2: Automation Hub | `ScheduledTaskStore`/`ScheduledTaskRunner`/`ScheduledTaskScheduler`, `SystemApi` tasks & webhooks | Needs cross-module triggers and run matrix. |
| Phase 2: Website Hosting | `ContentStore.getWebsiteFile`, `SimpleHttpServer.serveWebsite`, `serveWebsiteAsset` | Needs managed multi-site/config + access control. |
| Phase 2: Media Server | `FileStore`, `MimeTypes`, `ShareHandler`, `WebDavHandler` | Needs media indexing, transcoding-free streaming and playlists. |
| Phase 3: Notes Server | `DatabaseManager`/`FileStore` | Needs notes model, search, versioning. |
| Phase 3: Password Vault | `SecretBox`, `HostSecretBox`, `SecurityPaths`, Android Keystore, `MfaGate` | Needs encrypted vault records and locking. |
| Phase 3: Clipboard Sync | `ShareStore`, `RemoteSessionGuard`, `JsonStorage` encryption | Needs encrypted clipboard history and scoped sync. |
| Phase 4: QR Manager | `ui/qr`, `ShareQrActivity`, QR generation in sharing | Implemented: saved QR catalog (encrypted at rest), render/save API, QR Manager UI. Batch export can be added later without breaking API. |
| Phase 4: Database Browser | `DatabaseManager`, `SqlGuard`, `SqlWorkspaceActivity`, `DataApi` databases | Implemented: schema browser, guarded read/write query endpoint, saved query templates. Uses existing DB export endpoints; no duplicate DB system. |

### Cross-cutting components to reuse (do not duplicate)
- **Routing/auth**: `DataApi.dispatch` → `/api/v1/*`, `TokenPolicy` permissions,
  `ZeroTrustPipeline`, rate/token/quota/concurrency limits, `Auth`.
- **Storage**: `ContentStore.getDataRoot`, `StorageLayout`, `JsonStorage` encrypted
  atomic writes, `AtomicFile`, `SecurityPaths.restrict`.
- **Scheduling**: `ScheduledTaskRunner` / `ScheduledTaskScheduler` / `BackupScheduler`
  (AlarmManager; no WorkManager dependency).
- **Transfers**: `TransferManager`, `TransferStore`, `UploadSessionStore`.
- **Notifications/audit**: `SystemNotifier`, `WebhookDispatcher`, `SystemEventStore`,
  `SecurityEventStore`, `DiagnosticRedactor`.
- **UI**: `Theme.PhoneServer.Home` (forest green light theme, dark legacy theme
  preserved), `bg_home_card`, `bg_input_outline`, `DrawerSearch`, nav drawer.

## 2. Phase 1 implementation plan (incremental)

All new endpoints live under `/api/v1/modules/*` and inherit `DataApi`'s
authentication, Zero-Trust pre-flight, rate limits, quotas and concurrency
guards. Reads require `system.read` (or admin); writes require `system.write`
(or admin); destructive operations require admin. No `/admin` routes, no SQL
for new module state (JSON/encrypted JSON only), no new dependencies.

1. **Notification Hub** (`data/modules/notifications`, `ModulesApi`)
   - Encrypted config + bounded history (`NotificationHubStore`).
   - `NotificationHub.publish(...)`: severity filter, local Android notification
     via `SystemNotifier`, webhook dispatch via `WebhookDispatcher` + new
     `notification.hub` event, `SystemEventStore` audit. Never logs payloads.
   - API: `GET/PATCH /api/v1/modules/notifications`, `POST .../test`,
     `DELETE .../history`.
2. **Status Page** (`data/modules/status`)
   - `StatusPageStore`: encrypted config, bounded samples, incident log.
   - `StatusSnapshot` + `StatusPageCollector` from `DiagnosticsCenter`,
     `ServerStats`, `ServerService`, module stores (no secrets/paths/IPs).
   - `StatusPageRenderer`: escaped, self-contained HTML with forest-green
     light/dark palette; `/status/page` public (toggleable), `/status` JSON
     backward compatible.
   - API: `GET /api/v1/modules/status`, `PATCH .../config`,
     `POST .../incidents`, `PATCH .../incidents/{id}`.
3. **Download Manager** (`data/modules/downloads`)
   - `DownloadPolicy`: http/https only, no userinfo, reject loopback/link-local/
     metadata hosts, timeout and URL length caps, safe filename and destination
     containment under the existing PhoneServer downloads folder, per-run
     count/size quota.
   - Reuse `TransferManager` for resume/pause/cancel/retry/SHA-256; add listener
     registration so completion/failure feeds `NotificationHub`.
   - API: `GET/POST /api/v1/modules/downloads`,
     `POST .../downloads/{id}/{pause|resume|retry|cancel}`, `DELETE .../{id}`.
   - UI reuses existing `TransferManagerActivity` plus a new queue form.
4. **Photo Backup** (`data/modules/photo`)
   - `PhotoBackupConfig` + encrypted `PhotoBackupStore` index (media id →
     checksum, FileStore file id, size, dateModified, backedUpAt).
   - `PhotoBackupManager.runOnce`: MediaStore query (images + optional videos),
     permission/Wi-Fi guards, SHA-256 stream into unique temp file, dedupe by
     media index and FileStore checksum, upload via `FileStore.upload` (quota,
     safe names, project backup coverage), bounded per run, atomic index write,
     notification on completion/failure.
   - Scheduling via existing `ScheduledTask`/`ScheduledTaskRunner` with new
     `photo_backup` action (no duplicate scheduler).
   - API: `GET/PATCH /api/v1/modules/photo`, `POST .../photo/run`,
     `DELETE .../photo/index`.
5. **UI & docs**: `ModulesHubActivity` + per-module screens in the nav drawer
   with `DrawerSearch` aliases, forest-green design; `docs/modules/*.md` per
   module.
6. **Tests & verification**: JUnit4/Robolectric unit tests for every pure policy,
   store, renderer and API dispatch helper; run
   `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug` and fix all
   regressions before starting Phase 2.

## 3. Security acceptance criteria
- Zero-Trust pre-flight and `DataApi` auth on every sensitive endpoint.
- No secrets, credentials, device paths or client IPs in status page output or logs.
- All persistent module state in app-private, restricted, encrypted JSON.
- Strict URL, filename and path validation; no traversal or SSRF to loopback /
  cloud metadata addresses from Download Manager.
- Bounded history/index sizes; unique-temp atomic writes; cancellation and
  interruption safety.
