# Advanced Android Features — Phase 1: Foreground Service and Startup

Phase 1 hardens `ServerService` as a declared Android foreground service, adds a persistent status/connection notification with controls, makes boot and background startup respect user preferences and Android restrictions, and adds the first two entries of the **Advanced Android Features** settings section.

## Scope and platform facts

- `minSdk 24`, `targetSdk 34`, `compileSdk 34` (`app/build.gradle`).
- Declared permissions already present in `app/src/main/AndroidManifest.xml`: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`.
- `ServerService` is declared with `android:foregroundServiceType="dataSync"` and `android:exported="false"`. On Android 14 (API 34) `ServerForegroundNotification.startForeground` passes `ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC` explicitly; on older releases it uses the two-argument `startForeground`.
- No new third-party dependencies, no Jetpack Compose, no SQL, no system-setting changes.

## What changed

### Persistent status notification

`service/ServerForegroundNotification.java` owns channel `phone_server_channel` (`IMPORTANCE_LOW`) and notification ID `1001`. The notification is ongoing and shows real state:

| State | Title | Body |
| --- | --- | --- |
| `STARTING` | PhoneServer is starting | Preparing listener on port 8080 |
| `RUNNING` | PhoneServer is online | Local IP:port, HTTPS port when enabled/running, active client slots when > 0; expanded view adds client count and uptime |
| `FAILED` | PhoneServer needs attention | Sanitized start error (or generic port-bind message) |
| `STOPPING` | PhoneServer is stopping | Releasing listener and background work |

Three actions are always available: **Start** (`PendingIntent.getForegroundService` on API 26+, with `EXTRA_USER_INITIATED = true`), **Stop** (`PendingIntent.getService`), and **Open** (`MainActivity`). The notification refreshes on start, on success/failure, and every 30 seconds while the server runs, so address, HTTPS and client counts reflect real state rather than static text.

`ServerForegroundNotification.startForeground` catches `SecurityException`/`IllegalStateException`, records the failure in `ForegroundServiceStateStore`, and returns `false`; `ServerService.onStartCommand` then reports the failure and stops itself instead of running without a valid foreground notification.

### Safe start dispatch and bounded retries

`service/ForegroundStartHelper.java` centralizes every caller that dispatches `ServerService` actions. It calls `startForegroundService` on API 26+ and catches `ForegroundServiceStartNotAllowedException` (API 31+), `SecurityException`, and other runtime failures. When Android refuses a background start:

1. The error is sanitized with `SystemLogSanitizer` and stored in `ForegroundServiceStateStore` (encrypted, atomic JSON under `<filesDir>/system/foreground-service-state.json`).
2. A bounded deferred retry is scheduled via `AlarmManager.setAndAllowWhileIdle` with exponential backoff: 10s, 20s, 40s, 80s, 120s (max 5 attempts, `MAX_DEFERRED_ATTEMPTS`). `DeferredServerStartReceiver` cancels the retry chain if the server is no longer desired running.
3. `SystemNotifier.serverFailure` posts an alert so the user can open the app or tap Start in the notification.

Repeated bind failures are bounded by `MAX_CONSECUTIVE_START_FAILURES = 3` within `START_FAILURE_COOLDOWN_MS = 60_000`. Automatic starts are throttled during that window; explicit user actions (`EXTRA_USER_INITIATED = true`) are not. `ServerService` also cancels deferred retries and releases its partial wake lock in `onDestroy`, fixing a wake-lock leak on service teardown.

Callers updated to use `ForegroundStartHelper`: `BootReceiver`, `MainActivity` desired-state reconciliation, `HomeFragment`, `DashboardFragment`, `SystemManagementActivity`, `HttpsSetupActivity`, `WatchdogController`, `ServerRestartManager`, `ProcessManager`, `SystemApi`, and `RemoteApi`. Remote server control now returns HTTP 503 when the dispatch is refused instead of reporting success.

### Boot and reboot startup

`BootReceiver` still respects `ContentStore.getStartOnBoot`; when disabled it clears `desired_running`, cancels the watchdog and any deferred start alarm. When enabled it sets `desired_running`, schedules the watchdog, requests an `ACTION_START` foreground service start through `ForegroundStartHelper`, records the boot attempt, and schedules bounded deferred retries if the system refuses it. Any exception in the boot receiver is logged and recorded without crashing the boot process.

`MainActivity.onCreate` reconciles state: if `desired_running` is true, the server is not running, and no safe restart is in progress, it requests a foreground restart when the user opens the app. An explicit Stop clears `desired_running`, so the app will not restart the server on its own.

### Settings UI

`fragment_settings.xml` and `SettingsFragment` add the **Advanced Android Features** section with all 13 named entries. Phase 1 activates:

- **Server Service** (`ui/androidfeatures/ServerServiceActivity`): live status, real address/HTTPS/client/uptime details, Start/Stop/Restart controls, notification permission state and system notification settings link, plus persisted last-start diagnostics.
- **Startup & Reboot** (`ui/androidfeatures/StartupRebootActivity`): "Start server on boot" switch, boot-blocked diagnostics and desired-running state.

All remaining entries are visibly marked as planned for their phase (Phase 2/3/4/5) and are not clickable; they do not show fake metrics or placeholder actions. Both screens use the existing forest-green home theme and `values`/`values-night` colors.

## Android limitations (no guarantees)

- Android 8+ requires `startForeground` within five seconds of `startForegroundService`; `ServerService` calls it first in `onStartCommand`.
- Android 12+ restricts foreground-service starts from the background, including some post-boot windows. `BOOT_COMPLETED` and deferred alarms are best-effort only.
- Doze, App Standby, manufacturer auto-start controls and battery optimization can delay or block startup and network availability. Phase 3 will add manufacturer-aware guidance; Phase 1 does **not** silently change system settings.
- `POST_NOTIFICATIONS` is required on API 33+ for the notification to appear in the shade; without it, `startForeground` still runs and the notification is shown in Task Manager.
- Server authentication remains independent of local UI lock features. Diagnostics store sanitized error strings only — never credentials, tokens, or private keys.

## Verification status

### Automated (this Linux/aarch64 host)

- `./gradlew :app:compileDebugJavaWithJavac :app:compileDebugUnitTestJavaWithJavac :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
- New tests: `ServerForegroundNotificationTest`, `ForegroundStartHelperTest`, `BootReceiverPhase1Test`, `ForegroundServiceStateStoreTest`.
- `237` DB-backed Robolectric tests remain environment-skipped on Linux/aarch64 (SQLite native library limitation); they must remain passing on supported x86_64/macOS/Windows hosts or emulators.

### Requires a physical device (not verified here)

- Persistent notification appears with **Start**, **Stop**, **Open** while `ServerService` runs; tapping Stop stops the server and clears the notification.
- Reboot with **Start on boot** enabled and disabled; observe `Startup & Reboot` diagnostics when OEM battery restrictions block background startup.
- Revoke `POST_NOTIFICATIONS` on Android 13+ and confirm the foreground service still starts and is visible in Task Manager.
- Screen-off / Doze / Wi-Fi change behaviour over several hours, including wake-lock release after Stop.
