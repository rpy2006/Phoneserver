# Notification Hub (Phase 1)

One redacted publish point for user-visible module notifications. Instead of each
module independently calling Android notifications, webhooks and the system event
log, modules call `NotificationHub.publish(context, event, title, message, severity)`.

## Reused foundations

- `SystemNotifier.hubNotification` — notification channels, `POST_NOTIFICATIONS`
  permission guard, `ID_HUB = 3008`.
- `WebhookDispatcher` with new `notification.hub` event — HMAC signing, retries.
- `SystemEventStore` — bounded audit log.
- `SystemLogSanitizer` — strips Authorization/Bearer/token/api_key/secret patterns.
- `JsonStorage.writeJsonAtomic(..., true)` + `SecurityPaths.restrict` — encrypted
  app-private state.

## Behaviour

- `NotificationHubConfig`: `enabled`, `localEnabled`, `webhookEnabled`,
  `systemEventsEnabled`, `minSeverity` (`info` | `warning` | `critical`),
  `maxHistory` (20–500, default 150).
- `NotificationHub.publish` returns `null` when the hub is disabled or the
  severity is below the configured floor; otherwise it creates a bounded,
  sanitized `NotificationHubEntry`, dispatches to each enabled channel, logs it,
  and appends it to encrypted history.
- Callers must never pass secrets; `NotificationHubEntry` and the System Log
  Sanitizer redact common credential patterns defensively.
- Event names: `hub.test`, `photo.backup`, `download.status`, `status.incident`.

## Storage

`<filesDir>/modules/notification-hub-config.json` and
`notification-hub-history.json` (AES-GCM encrypted via `JsonStorage`).

## HTTP API (`/api/v1/modules`)

| Method | Path | Permission | Description |
| --- | --- | --- | --- |
| GET | `/api/v1/modules/notifications?limit=50` | `system.read` | Config + newest-first delivery history (1–200). |
| PATCH | `/api/v1/modules/notifications` | `system.write` | Update policy fields. |
| POST | `/api/v1/modules/notifications/test` | `system.write` | Publish a test event (`title`, `message`, `severity`). |
| DELETE | `/api/v1/modules/notifications/history` | admin | Clear delivery history. |

## UI

Navigation drawer → **Modules** → **Notification Hub**: policy switches, minimum
severity, history cap, test publisher, recent delivery list and clear history.

## Tests

`NotificationHubModuleTest` (Robolectric): severity filtering, config clamping,
entry sanitization/round-trip, bounded history and clearing.
