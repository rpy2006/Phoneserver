# Advanced Android Features — Phase 2: Network Monitoring, Reconnection, and Transfer Notifications

Phase 2 adds network-change detection, bounded reconnection with exponential backoff, and actionable transfer notifications. It reuses the Phase 1 foreground service and deferred-start helper, the existing `TransferManager` / `TransferStore`, and `AutomationSettings` JSON settings. Java/XML only; no new dependencies, no SQL, no Compose.

## What changed

### Network monitoring (`service/NetworkMonitor.java`)

- Uses `ConnectivityManager.registerDefaultNetworkCallback` (available at `minSdk 24`) while `ServerService` runs, unregistering on user Stop and service destruction.
- Records real observations in encrypted/atomic `data/system/NetworkMonitorStateStore` (`<filesDir>/system/network-monitor-state.json`): last network type (`wifi`, `cellular`, `ethernet`, `vpn`, `none`, `unknown`), availability (`available`, `lost`, `unavailable`), last change time, reconnect attempts/failures, paused flag, and sanitized last error. No fake metrics, no credentials/tokens/private keys.
- **Network Monitoring** screen (`ui/androidfeatures/NetworkMonitoringActivity`) shows live status and a switch to enable/disable monitoring.

### Bounded reconnection and backoff

- `AutomationSettings` (existing JSON settings store) adds user-controlled, clamped preferences: `networkMonitoringEnabled`, `autoReconnectEnabled`, `reconnectMaxAttempts` (1–10, default 5), `reconnectBaseDelaySeconds` (5–300, default 10), `notifyTransfers`, `notifyTransferCompletion`, `notifyTransferFailure`.
- On an `onAvailable` event, if monitoring and auto-reconnect are enabled, `desired_running` is true, and the server is not running, `NetworkMonitor` requests an automatic start through `ForegroundStartHelper` (the Phase 1 helper that respects Android 12+ background-start limits).
- If the system refuses the automatic start, `NetworkMonitor` schedules a bounded deferred retry through `ForegroundStartHelper.scheduleDeferredStartAt` with exponential backoff starting from the configured base delay and capped at 120 seconds / 5 helper attempts. When the configured attempt limit is reached, reconnection pauses, a sanitized explanation is recorded, and `SystemNotifier.serverFailure` alerts the user.
- When `ServerService` confirms it is running (`NetworkMonitor.onServerRunning`), reconnect counters and paused state reset.
- **Reconnection Settings** screen (`ui/androidfeatures/ReconnectionSettingsActivity`) exposes the switches, attempt/delay limits, saved diagnostics, and a “Reset state” control (clears counters/pause only; does not change system settings).

### Transfer notifications and actions

- `service/TransferNotificationHelper` posts notifications on channel `phone_server_transfers` (`IMPORTANCE_LOW`) whenever `TransferManager` changes a transfer's status. Running transfers show real transferred/total bytes and percentage plus **Pause** and **Cancel** actions; paused/failed transfers show **Resume** or **Retry** and **Cancel**; every notification has **Open** (`TransferManagerActivity`). Terminal notifications are auto-canceled.
- `service/TransferActionReceiver` (`android:exported="false"`) receives those actions and dispatches to the existing `TransferManager.pause/resume/cancel/retry` methods, persisting the status update and refreshing the notification. All `PendingIntent`s are immutable and include a transfer ID only.
- Transfer names and error strings are sanitized with `SystemLogSanitizer` before being shown in notifications, so query-string passwords/tokens and bearer tokens are redacted.
- **Transfer Notifications** screen (`ui/androidfeatures/TransferNotificationsActivity`) toggles notifications overall, completion alerts, failure/cancel alerts, and links to system notification settings (API 26+ `ACTION_APP_NOTIFICATION_SETTINGS`, older `ACTION_APPLICATION_DETAILS_SETTINGS`).

All three Phase 2 rows in **Settings → Advanced Android Features** are now active; Phase 3–5 rows remain visibly planned.

## Android limitations (no guarantees)

- Network callbacks are registered only while `ServerService` is alive. If Android kills the process while the server was desired running, `MainActivity` still performs its best-effort reconciliation on app open; the monitor does not run as a separate always-on service.
- Android 12+ background foreground-service start restrictions, Doze, App Standby, and OEM battery restrictions can still block or delay reconnection. Deferred alarms are best-effort and bounded.
- The app never changes Wi-Fi/mobile data, battery optimization, or notification settings on the user's behalf; it only reads state and opens system settings when the user taps the link.
- Notification visibility still depends on `POST_NOTIFICATIONS` (API 33+) and system notification settings. Transfer actions are best-effort and operate only on transfers already managed by the existing `TransferManager`.
- Server authentication remains independent of notification actions and any local UI lock. Diagnostics and notifications never expose credentials, tokens, or private keys.

## Verification status

### Automated (this Linux/aarch64 host)

- `./gradlew :app:compileDebugJavaWithJavac :app:compileDebugUnitTestJavaWithJavac :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`
- New tests: `NetworkMonitorStateStoreTest`, `NetworkMonitorTest`, `TransferNotificationHelperTest`, `TransferActionReceiverTest`.
- `237` DB-backed Robolectric tests remain environment-skipped on Linux/aarch64 (SQLite native library limitation); they must remain passing on supported x86_64/macOS/Windows hosts or emulators.

### Requires a physical device (not verified here)

- Wi-Fi ↔ cellular ↔ offline transitions while the foreground server is running; verify recorded network type/status, bounded reconnect attempts, and pause/alert after the configured limit.
- Revoke `POST_NOTIFICATIONS` on Android 13+ and confirm transfer notifications are suppressed while transfers continue to work.
- Start a download, verify progress/completion notification and **Pause / Resume / Cancel** actions against real `TransferManager` state.
- Doze / screen-off / OEM battery-restriction behaviour on automatic reconnection.
