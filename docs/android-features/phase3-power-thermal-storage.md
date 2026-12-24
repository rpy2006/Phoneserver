# Advanced Android Features — Phase 3: Battery Optimization, Wake Locks, Power/Thermal and Storage Diagnostics

Phase 3 adds manufacturer-aware battery-optimization guidance, a configurable partial wake-lock policy, and real battery/thermal/CPU/memory/storage diagnostics. It reuses the existing `AutomationSettings` JSON store, `ResourceMonitor`, `ContentStore`, `JsonStorage` encryption, and the Phase 1 foreground service lifecycle. Java/XML only; no new dependencies, no SQL, no Compose, no silent system-setting changes.

## What changed

### Battery Optimization (`service/BatteryOptimizationHelper.java`, `ui/androidfeatures/BatteryOptimizationActivity.java`)

- Reads `PowerManager.isIgnoringBatteryOptimizations()` (available at `minSdk 24`) and shows the real status. No new permission is required.
- Detects `Build.MANUFACTURER` / `Build.MODEL` (sanitized, truncated label) and shows manual, manufacturer-specific steps for Xiaomi/MIUI, Huawei/EMUI/HarmonyOS, OPPO/ColorOS, vivo/Funtouch/OriginOS, Samsung/One UI, OnePlus/OxygenOS, Sony/STAMINA, and generic Android Doze/App Standby.
- **Open battery settings** launches `Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` (falling back to app details), where the user decides. The app never flips Doze, battery saver, autostart, or OEM toggles itself. **Re-check** re-reads the live state.
- Shows the read-only `Start on boot` preference so the user can distinguish app preference from OS restrictions.

### Configurable wake-lock policy (`service/WakeLockManager.java`, `data/system/WakeLockState.java`, `WakeLockStateStore.java`, `ui/androidfeatures/WakeLockManagementActivity.java`)

- `AutomationSettings` gains `wakeLockEnabled` (default `true`) and `wakeLockTimeoutMinutes` (1–240, default `30`, clamped on save/load).
- `WakeLockManager` acquires `PhoneServer::ServerLock` as a `PARTIAL_WAKE_LOCK` with an **explicit bounded timeout** (`acquire(timeoutMs)`) and `setReferenceCounted(false)`. Renewal runs at half the timeout (clamped to 30 s–5 min), so a lost renewal cannot leave a permanently held lock.
- `ServerService` applies the policy when the foreground service starts, reschedules renewal on its existing HandlerThread, and releases the wake lock and cancels renewal on user Stop and `onDestroy`. Disabling the policy releases any held lock immediately. The previous untimed `acquire()` (lint `WakelockTimeout`) is gone.
- Real diagnostics (enabled/timeout, held state, acquire/release timestamps, acquire/failure counts, sanitized last error) are persisted in encrypted/atomic `<filesDir>/system/wakelock-state.json`. Manually releasing while the policy is enabled and the server is running is temporary — the next renewal re-acquires it until the policy is disabled or the server stops.
- A partial wake lock only keeps this process's CPU awake; it does not keep the screen on, bypass Doze/App Standby, or override manufacturer restrictions.

### Battery & Thermal diagnostics (`service/PowerDiagnostics.java`, `data/system/PowerSnapshot.java`, `PowerDiagnosticsStateStore.java`, `ui/androidfeatures/BatteryThermalActivity.java`)

- Uses the existing `ResourceMonitor.sample()`: battery percent/charging/temperature from `ACTION_BATTERY_CHANGED`, CPU from `/proc/stat` or `/proc/loadavg` when readable (otherwise this app's own process CPU time via `DeviceStats`), RAM from `ActivityManager.MemoryInfo`, and app PSS from `Debug.MemoryInfo`.
- Thermal level uses `PowerManager.getCurrentThermalStatus()` on Android 10 (API 29)+ with labels `None` (0) through `Shutdown` (6). On older devices or when the platform returns no value, the UI shows `Unavailable` rather than inventing temperature or thermal state.
- Also shows battery-optimization status and wake-lock policy/held state, plus a sanitized manufacturer label. The last snapshot is saved in encrypted/atomic `<filesDir>/system/power-diagnostics-state.json`. NaN/infinite floats are serialized as JSON `null` so unavailable readings never break persistence.

### Storage Diagnostics (`service/StorageDiagnostics.java`, `data/system/StorageSnapshot.java`, `StorageDiagnosticsStateStore.java`, `ui/androidfeatures/StorageDiagnosticsActivity.java`)

- `StatFs` reads real total/usable/used capacity on the configured `ContentStore.getDataRoot()` and on shared storage when mounted (`Environment.MEDIA_MOUNTED`).
- PhoneServer's data footprint is a **bounded estimate** (`ResourceMonitor.safeFolderSize`, depth 2, max 2,500 files); app-private file size uses depth 1 / max 500 files. No file names, media contents, or secrets are recorded.
- Displays full-storage-access state and compares usable space against the existing `AutomationSettings.storageWarningMb` threshold without deleting anything. Last snapshot is saved in encrypted/atomic `<filesDir>/system/storage-diagnostics-state.json`.
- **Storage settings** opens `Settings.ACTION_APPLICATION_DETAILS_SETTINGS` for the app (public API; no hidden `ACTION_STORAGE_SETTINGS` constant).

All four Phase 3 rows in **Settings → Advanced Android Features** are now active; the Phase 4–5 rows remain visibly planned.

## Permissions and compatibility

- Uses existing `WAKE_LOCK`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`, and storage permissions. No new manifest permission is needed for battery-optimization state, thermal status, or `StatFs`.
- `minSdk 24`, `targetSdk 34`, compile SDK 34. `PowerManager.getCurrentThermalStatus()` is guarded by `Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q`.

## Android limitations (no guarantees)

- Battery-optimization exemption (or OEM autostart) is user-controlled. Even when granted, Android 12+ background foreground-service start limits, Doze, App Standby, and OEM killers can still stop or delay the server. Startup and uptime remain best-effort.
- A partial wake lock does not guarantee service survival or prevent process kills under memory pressure; the bounded timeout and renewal are a safety net, not an uptime promise.
- `/proc/stat`, `/proc/loadavg`, battery temperature, and thermal status are kernel/ROM dependent; unavailable readings are explicitly shown as `Unavailable`.
- Storage footprint scanning is bounded and therefore an estimate, and shared-storage capacity is unavailable when external storage is not mounted or accessible.
- Diagnostics and persisted states never include credentials, tokens, private keys, file names, or media contents. Server authentication remains independent of any local UI lock or system setting.

## Verification status

### Automated (this Linux/aarch64 host)

- `./gradlew :app:compileDebugJavaWithJavac :app:compileDebugUnitTestJavaWithJavac :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
- New tests: `BatteryOptimizationHelperTest`, `WakeLockManagerTest`, `PowerDiagnosticsTest`, `StorageDiagnosticsTest`.
- `237` DB-backed Robolectric tests remain environment-skipped on Linux/aarch64 (SQLite native library limitation); they must remain passing on supported x86_64/macOS/Windows hosts or emulators.

### Requires a physical device (not verified here)

- Battery-optimization status before and after manually granting exemption on Android and on MIUI/EMUI/ColorOS/Funtouch/One UI devices; confirm the settings intent reaches the right screen.
- Wake-lock acquisition/renewal with screen off, then verify `PhoneServer::ServerLock` is released after user Stop and after process/service teardown (`dumpsys power`).
- Thermal status transition on a device that exposes `PowerManager.getCurrentThermalStatus()` (API 29+), plus battery percentage/temperature accuracy against system Battery settings.
- Storage Diagnostics capacity/footprint accuracy against system Storage settings and with `MANAGE_EXTERNAL_STORAGE` granted vs revoked.
