# Advanced Android Features — Phase 4: Biometric App Lock, Quick Settings Tile, and Home-Screen Widgets

Phase 4 adds an opt-in local biometric app lock with device-credential fallback, a Quick Settings tile, and a home-screen widget. All three use the existing Java/XML architecture, `AutomationSettings`, encrypted atomic JSON state stores, and the Phase 1 `ForegroundStartHelper`. No new dependencies, no Compose, no SQL, no silent system-setting changes.

## What changed

### Biometric App Lock (`ui/androidfeatures/AppLockManager.java`, `AppLockActivity.java`, `BiometricAppLockActivity.java`, `data/system/AppLockState.java`, `AppLockStateStore.java`)

- Opt-in only: `AutomationSettings.appLockEnabled` defaults to `false`; `appLockTimeoutMinutes` (1–60, default `5`) is clamped on save and load.
- Uses `BiometricPrompt` through the existing `androidx.biometric:biometric` dependency with `DEVICE_CREDENTIAL` fallback so a PIN, pattern, or password can unlock when biometrics are unavailable or fail.
- Authenticator selection follows the library's supported combinations across `minSdk 24`–`targetSdk 34`: `BIOMETRIC_STRONG | DEVICE_CREDENTIAL` on Android 11 (API 30)+, and `BIOMETRIC_WEAK | DEVICE_CREDENTIAL` on older releases (API 28–29 reject `BIOMETRIC_STRONG | DEVICE_CREDENTIAL`).
- Enabling the gate requires a successful unlock first, so the owner cannot accidentally lock themselves out. `MainActivity.onResume` launches `AppLockActivity` when the gate is active; `onUserInteraction` extends the session, and returning after the configured inactivity timeout re-locks.
- **Fail open:** if no biometric or secure screen lock is available after enabling, the local lock is not enforced and the reason is recorded in sanitized diagnostics, so the owner is never permanently locked out. The settings screen shows live authenticator availability and offers a link to Android's biometric enrollment / security settings.
- Persisted diagnostics (enabled flag, timeout, last unlock/lock timestamps, lock/unlock/failed counts, sanitized last error) live in encrypted/atomic `<filesDir>/system/app-lock-state.json`. No biometric data, PINs, passwords, tokens, or keys are stored or transmitted.
- **Server authentication is independent:** this gate only covers the local app UI. It does not disable the foreground server, does not change HTTP credentials, API tokens, or remote authorization, and does not encrypt files.

### Quick Settings Tile (`service/ServerTileService.java`, `ui/androidfeatures/QuickSettingsTileActivity.java`)

- A `TileService` (`BIND_QUICK_SETTINGS_TILE`) shows real server status: on/starting/needs attention/off with a sanitized detail line (local address and port, or sanitized last start error).
- Tapping the tile stops a running/starting server or starts a stopped/failed server through `ForegroundStartHelper`, marking explicit tile taps as user-initiated and recording blocked-start reasons as sanitized diagnostics.
- `ServerService` calls `ServerTileService.requestRefresh()` on status transitions so the bound tile re-reads live status. The settings screen shows tile tap counts, last action, last blocked reason, and manual Start/Stop/Refresh controls.

### Home-Screen Widgets (`service/ServerStatusWidgetProvider.java`, `res/xml/server_status_widget_info.xml`, `res/layout/widget_server_status.xml`, `ui/androidfeatures/HomeScreenWidgetsActivity.java`)

- An `AppWidgetProvider` renders the same real status in a rounded forest-green card with **Start**, **Stop**, and **Open** controls. `updatePeriodMillis="0"` avoids periodic polling; widgets refresh on status transitions from `ServerService` and on widget taps.
- Start/Stop broadcast actions go through `ForegroundStartHelper` (`startServer(context, true)` / `stopServer(context)`), and Open launches `MainActivity` via an immutable PendingIntent.
- Diagnostics (installed widget instance count, refresh count/timestamp, tap count/action, sanitized last blocked reason) are persisted in encrypted/atomic `<filesDir>/system/control-surface-state.json`, shared with the Quick Settings tile.

### Navigation and shared status

- `ServerStatusProvider` is the single source of status text, icon, and start/stop action for the tile, widget, and their settings screens. Detail strings are sanitized with `SystemLogSanitizer` and truncated to 96 characters.
- All three Phase 4 rows in **Settings → Advanced Android Features** are active; only the **Crash Reports** (Phase 5) row remains visibly planned.

## Permissions and compatibility

- Reuses existing `USE_BIOMETRIC`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, and `POST_NOTIFICATIONS` permissions. No new permission is needed for the tile or widget.
- `minSdk 24`, `targetSdk 34`, compile SDK 34. The tile is declared with `BIND_QUICK_SETTINGS_TILE`; the widget receiver is not exported and declares `android.appwidget.provider` metadata.

## Android limitations (no guarantees)

- A local biometric gate is not file encryption and does not replace Android's lock screen or HTTP server authentication. It fails open when no authenticator is available.
- Android 12+ background foreground-service start limits, Doze, App Standby, and manufacturer battery restrictions can still refuse or delay Start from a tile, widget, or boot. Tile/widget taps are marked user-initiated, but success is not guaranteed; open PhoneServer to retry and check Foreground Service diagnostics for the sanitized reason.
- Tile/widget refresh and widget placement depend on the launcher and system UI; some launchers restrict widget updates or pinning. No periodic or guaranteed background refresh is used.
- Diagnostics and persisted states never include credentials, tokens, private keys, biometric data, or file contents.

## Verification status

### Automated (this Linux/aarch64 host)

- `./gradlew :app:compileDebugJavaWithJavac :app:compileDebugUnitTestJavaWithJavac :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
- New tests: `AppLockManagerTest`, `ServerStatusProviderTest`, `ServerTileServiceTest`, `ServerStatusWidgetProviderTest`.
- `237` DB-backed Robolectric tests remain environment-skipped on Linux/aarch64 (SQLite native library limitation); they must remain passing on supported x86_64/macOS/Windows hosts or emulators.

### Requires a physical device (not verified here)

- Enable the app lock with a fingerprint and with device-credential fallback, then verify cold start, background/foreground return timeout, Lock now, and that disabling works.
- Remove all biometrics and the screen lock while enabled and confirm the local gate fails open with a recorded reason.
- Add the Quick Settings tile on Android 7–14 skins, verify live status and Start/Stop taps, and confirm blocked background starts show a sanitized reason.
- Add the home-screen widget on different launchers, verify Start/Stop/Open, status refresh after starting/stopping from the app, and behavior after device reboot.
- Confirm HTTP server authentication remains enforced independently while the local app lock is enabled or disabled.
