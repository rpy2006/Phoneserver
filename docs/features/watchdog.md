# Server Watchdog

PhoneServer includes an in-app watchdog that monitors local server health and can recover an unexpectedly stopped/unhealthy server.

## Health monitoring

- Runs on a scheduled `AlarmManager` check (`ServerWatchdog` / `ServerWatchdogReceiver`).
- Uses `WatchdogHealthProbe` to call the local loopback endpoint `GET http://127.0.0.1:8080/api/v1/health`.
- A check is healthy when the server process is running and the heartbeat returns HTTP 200 with an online PhoneServer response.
- Tracks last check, last healthy heartbeat, latency, uptime display, failure count, recovery counters, and recent history.

## Automatic recovery

- Triggered only when the server is desired-running and monitoring detects an unhealthy/stopped state.
- Recovery uses the existing `ServerService` lifecycle: `ACTION_RESTART` when the process is alive but the heartbeat fails, `ACTION_START` when it is stopped. It never creates a second server instance.
- Retry intervals are fixed: **5s, 15s, 30s, 60s**.
- Attempts are bounded by the configured max retries (1–4). Duplicate recovery/restart loops are avoided with recovery state and alarm cancellation on user stop/disable.
- User data is never deleted/reset by watchdog recovery.

## Dashboard and controls

- Native screen: `WatchdogDashboardActivity`.
- Shows health, uptime, watchdog status, successful/failed recoveries, and recent failure history.
- Manual controls: **Health Check** and **Restart Server**.
- Settings: enable/disable monitoring, enable/disable automatic recovery, monitoring interval, max retries, failure notifications.

## Storage

Stored in app-private encrypted JSON files under `files/system/`:

- `watchdog-settings.json` — settings.
- `watchdog-state.json` — counters/last status.
- `watchdog-history.json` — bounded newest-first history (200 entries).

## Notes

- The watchdog reuses the existing foreground service lifecycle and notification channels.
- `/admin` routes are not used.
- Automatic recovery is best-effort on Android; exact timing can be affected by Doze/background restrictions.
