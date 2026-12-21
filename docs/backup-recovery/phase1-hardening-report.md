# Backup and Disaster Recovery 2.0 — Phase 1 hardening report

Date: 2026-12-21  
Base commit: `6cd4ffa`  
Commit status: **not committed, not pushed**  
Phase 2 status: **not started**

## Goal

Harden the existing backup/restore/scheduling infrastructure without redesigning
it, changing backup formats or APIs, adding SQL/Jetpack Compose, or introducing
a second backup system.

## Delivered code

### Atomic file handling

| File | Purpose |
|---|---|
| `data/storage/AtomicFile.java` | New shared helper. Every write goes to a unique sibling `.tmp`; publishing moves an existing target aside, renames the new file into place, restores the previous file if the final rename fails, and removes the previous copy only after success. Cleanup removes only names matching the hardened unique-temp pattern. |
| `data/storage/BackupArchive.java` | `create` uses `AtomicFile` instead of the fixed `<archive>.tmp`; stale partial archives are never truncated or reused. |
| `data/storage/BackupCrypto.java` | `encrypt`/`decrypt` use unique sibling temp files and clean up on every failure path, including wrong-password GCM failures. |
| `data/storage/BackupPackageFormat.java` | `create`/`extractPayload` use unique sibling temp files; payload SHA-256 is checked before publishing the decrypted/extracted payload. |
| `data/storage/ImportExportService.java` | `atomicWriteJson`/`atomicWriteJsonArray` use the same safe publish helper instead of fixed `.tmp` plus delete-then-rename. |

### BackupManager

- Added a per-project `ReentrantLock` around `create`, `delete`, `restore`, and
  `importArchive`, preventing concurrent backup/restore from racing on one
  project while still allowing different projects in parallel.
- Cleans stale archive temp siblings for a project before creating a new
  backup.
- Treats the database insert as the commit point: a failure while checksumming
  or writing the archive still deletes the unpublished archive, but a later
  retention/touch/log failure can no longer delete a committed, restorable
  backup.
- `enforceRetention` removes all archive variants (`.psbak`, `.zip.enc`,
  `.zip`) and retains the database row if any file deletion fails, so a backup
  is never orphaned by a failed cleanup.
- Rollback/recovery siblings use unique names instead of a single
  millisecond-based name, so an interrupted restore cannot overwrite an
  earlier rollback copy.

### Scheduling and configuration

- `BackupScheduler` has a process-wide `AtomicBoolean` guard. An overlapping
  pass returns a failure result with `a backup pass is already running` and
  leaves `lastRunAt`/`nextRunAt`/status untouched.
- The run result status is now persisted from `finally` for both success and
  unexpected runtime failures, and the guard is always released afterwards.
- Scheduled retention is clamped to `1..BackupManager.MAX_BACKUPS_PER_PROJECT`.
- `BackupSchedule.fromJson` clamps `intervalHours` to `1..168` and
  `retainPerProject` to `1..25`; `BackupScheduleStore.save` normalizes through
  `fromJson` so invalid values cannot enter the cache or encrypted JSON file.
- `computeNextRun` handles a near-overflow `lastRunAt` by scheduling a future
  retry instead of returning a past time.

## Safety properties preserved

- Existing `.zip` / `.psbak` formats, archive entry names, JSON schema, API
  routes, Java/XML structure, and user data are unchanged.
- Authenticated AES-GCM encryption and PBKDF2 key derivation remain intact.
- SHA-256 is still verified before decrypt/restore/validate/preview.
- No plaintext passwords, backup encryption passwords, or secrets are written
  to logs or JSON by this phase.
- Path-traversal checks for project/backup IDs and archive entry names are
  unchanged and still enforced.

## Regression tests

New or extended tests:

- `AtomicFileTest` — unique temp names, stale temp preservation, safe publish,
  missing-temp failure, and selective cleanup.
- `BackupArchiveTest` — stale temp preservation and replacement without
  leftover siblings.
- `BackupCryptoTest` — stale temp preservation, wrong-password failure cleanup,
  round-trip.
- `BackupPackageFormatTest` — stale temp preservation and payload extraction.
- `BackupScheduleTest` — config clamping, malformed-type defaults, overflow
  scheduling.
- `BackupManagerTest` — retention, all-variant delete, traversal rejection,
  stale temp cleanup.
- `BackupSchedulerTest` — run status, overlap guard without status mutation.
- `ImportExportServiceTest` — config import does not reuse a stale atomic-write
  temp.

## Verification

Command:

```bash
ANDROID_HOME=/tmp/android-sdk ANDROID_SDK_ROOT=/tmp/android-sdk \
  bash ./gradlew :app:compileDebugJavaWithJavac \
    :app:compileDebugUnitTestJavaWithJavac \
    :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --console=plain
```

Final results are recorded in `docs/backup-recovery/PHASE1_VERIFICATION.md`.

## Known host limitation

This workspace runs on aarch64 Linux. Robolectric's SQLite backend has no
native runtime for this host, so `DataTestSupport.assumeRobolectricRuntimeSupported()`
skips all database-backed Robolectric tests here, including `BackupManagerTest`,
`BackupSchedulerTest`, and `ImportExportServiceTest`. An attempted x86_64 JDK
under `qemu-x86_64-static` aborts inside the JVM and was abandoned. These tests
compile successfully and must be executed on a supported x86_64 Linux/macOS
host or a real device before Phase 1 is considered fully runtime-verified.

No manual on-device backup/restore/schedule verification was performed.
