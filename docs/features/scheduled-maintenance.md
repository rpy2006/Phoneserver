# Scheduled Maintenance

Scheduled Maintenance runs safe PhoneServer-owned cleanup and health tasks on a schedule or manually.

## Tasks

- Clear temp/cache files (PhoneServer view cache only).
- Remove expired/revoked sharing links.
- Clean old logs (system event pruning by configured retention).
- Verify backup integrity (existing backup validation).
- Check storage usage.
- Run server health checks.
- Detect corrupted/inconsistent JSON data/config stores.

## Schedule and controls

- Per-task schedules: manual, daily, weekly, monthly, or custom date/time.
- Enable/disable per task and run manually from the Maintenance dashboard.
- Dashboard shows next run, last run, status, duration, details/errors, and recent history.
- State/history are stored in encrypted app-private JSON under `files/system/`.

## Safety

- Runs off the main thread via `AlarmManager` + background receiver thread (existing scheduling pattern, no WorkManager dependency).
- Duplicate execution is guarded per task.
- Cleanup is limited to PhoneServer-owned temp/cache/log/config records; it does not delete user project files or stored content.
- Backup verification does not modify backups.
- JSON checks report issues; they do not auto-delete active JSON/config files.

## Notifications

- Maintenance start/completion/failure notifications.
- Storage warning notification when storage check detects low free space.
- Backup verification result notification.

## Limitations

- Alarms are inexact and may be delayed by Android battery/background restrictions.
- Custom one-time runs do not auto-reschedule after completion.
- Log cleanup currently prunes PhoneServer system events; access/security logs are still bounded by existing log stores/rotation.
- Manual on-device UI verification was not performed in this environment.
