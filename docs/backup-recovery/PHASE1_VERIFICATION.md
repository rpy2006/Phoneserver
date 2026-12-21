# Phase 1 verification record

Date: 2026-12-21  
Command:

```bash
ANDROID_HOME=/tmp/android-sdk ANDROID_SDK_ROOT=/tmp/android-sdk \
  bash ./gradlew :app:compileDebugJavaWithJavac \
    :app:compileDebugUnitTestJavaWithJavac \
    :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --console=plain
```

Result: `BUILD SUCCESSFUL in 4m 15s` (51 actionable tasks: 16 executed,
35 up-to-date). This run was executed after the final Phase 1 source and test
edits.

## Compilation

- `:app:compileDebugJavaWithJavac` — success.
- `:app:compileDebugUnitTestJavaWithJavac` — success.

## Unit tests

`:app:testDebugUnitTest` — success:

- 661 tests, 237 skipped, **0 failures, 0 errors**.

Backup/recovery-focused suites:

| Suite | Tests | Skipped | Failures | Errors |
|---|---:|---:|---:|---:|
| `AtomicFileTest` | 4 | 0 | 0 | 0 |
| `BackupArchiveTest` | 10 | 0 | 0 | 0 |
| `BackupCryptoTest` | 5 | 0 | 0 | 0 |
| `BackupPackageFormatTest` | 3 | 0 | 0 | 0 |
| `BackupScheduleTest` | 7 | 0 | 0 | 0 |
| `BackupIntegrityVerifierTest` | 2 | 0 | 0 | 0 |
| `BackupManagerTest` | 22 | 22 | 0 | 0 |
| `BackupSchedulerTest` | 2 | 2 | 0 | 0 |
| `ImportExportServiceTest` | 6 | 6 | 0 | 0 |

The skipped suites compile and are collected, but their assertions do not run
on this aarch64 Linux host because Robolectric has no SQLite native runtime for
this architecture. `DataTestSupport.assumeRobolectricRuntimeSupported()` skips
them before any database is touched. They must be run on a supported x86_64
Linux/macOS host or a real device for full Phase 1 runtime verification.

## Lint

`:app:lintDebug` — success:

- **0 errors**, 2557 warnings.
- Report: `app/build/reports/lint-results-debug.html`.
- No new error-level lint issue was introduced by Phase 1.

## APK

`:app:assembleDebug` — success:

- `app/build/outputs/apk/debug/app-debug.apk`
- SHA-256: `73eb14f7756f2f784a3bb8ccea8fa8e3d15104fc96e5c9c669762284fc821a88`

## Phase gate

Phase 1 code and all locally runnable verification are complete. The Phase 1
runtime gate is **not fully closed on this host** because the database-backed
`BackupManagerTest`, `BackupSchedulerTest`, and `ImportExportServiceTest`
assertions are skipped. Per project decision, the gate stays closed and Phase 2
has not been started. The skipped suites must be run on a supported x86_64
Linux/macOS host or a real device before Phase 2 begins.
