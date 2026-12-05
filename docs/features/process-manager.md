# Process Manager

PhoneServer includes a native Process Manager for PhoneServer-owned services, schedulers and scheduled tasks.

## Process monitoring

- Shows active/stopped/scheduled status for:
  - HTTP/HTTPS server foreground service
  - Server Watchdog alarm scheduler
  - Backup scheduler
  - Scheduled task scheduler
- Shows process start time (when known) and last activity.
- Shows app CPU usage and device RAM usage.
- Shows running/queued task counts.

## Process controls

- Start/stop/restart supported PhoneServer services and schedulers.
- Controls are limited to PhoneServer-owned components.
- The app never attempts to kill unrelated Android apps or system processes.
- Duplicate server starts are prevented by the existing `ServerService` lifecycle checks.

## Task management

- Lists scheduled tasks with status: running, queued, completed, failed, disabled, cancelled, retry.
- Supports run now, pause, resume, and cancel for scheduled tasks.
- Pause/resume works by disabling/enabling the task schedule; a task that is already executing cannot be force-stopped safely inside Android.
- Running task execution is guarded to prevent duplicate execution.
- Shows recent task execution history from the existing task history store.

## UI

- Native Java/XML screen: `ProcessManagerActivity`.
- Search and status filters for tasks.
- Manual refresh.
- Forest-green accent and existing light/dark theme resources.

## Limitations

- CPU is reported as PhoneServer app-process CPU, not whole-device CPU (Android restricts system-wide CPU stats).
- "Processes" are PhoneServer-owned services/schedulers, not all Android OS processes.
- Background execution remains subject to Android battery/background restrictions.
