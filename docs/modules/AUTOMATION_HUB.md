# Automation Hub (Phase 2)

Event-driven cross-module rules that react to system and Notification Hub events.
Rules do not implement their own execution engine: every action delegates to an
existing service (`ScheduledTaskRunner`, `WebhookDispatcher`, `NotificationHub`).

## Reused foundations

- `ScheduledTaskStore` / `ScheduledTaskRunner` — `task` actions.
- `WebhookDispatcher.emit` — emits system events into `AutomationEngine.onEvent`;
  `deliverNow` used for `webhook` actions.
- `NotificationHub` (new `automation.rule` event) — `notify` actions.
- `SystemEventStore` / `SystemLogSanitizer` — failures and redaction.
- `JsonStorage.writeJsonAtomic(..., true)` + `SecurityPaths.restrict` —
  encrypted app-private state.

## Behaviour

- `AutomationConfig`: `enabled` (default true), `maxHistory` (20–200, default 100).
- `AutomationRule`: sanitised `name`, validated `triggerEvent`, `action`
  (`task` | `webhook` | `notify`), `targetId` (existing task/webhook id; empty
  for notify), `severity`, `cooldownSeconds` (0–86400), `enabled`, `runCount`,
  `lastStatus`, `lastError`. Cap: 50 rules (`AutomationConfig.MAX_RULES`).
- `AutomationPolicy` exposes the allowed trigger set (`WebhookDispatcher.ALL_EVENTS`
  plus Notification Hub events) and builds the trigger × action matrix.
- `AutomationEngine` runs matched rules on a single daemon worker. `EXECUTING`
  deduplicates in-flight rules and `ThreadLocal` depth is capped at 2, so a rule
  or chained event can never recursively trigger itself indefinitely.
- `WebhookDispatcher.emit` calls `AutomationEngine.onEvent` inside try/catch so
  automation failures never break webhook delivery.
- `automation.rule` is included in `TRIGGER_LIST`, but a rule targeting it can
  only fire at most twice per chain (depth cap) and respects its cooldown.

## Storage

`<filesDir>/modules/automation-config.json`, `automation-rules.json`,
`automation-history.json` (AES-GCM encrypted via `JsonStorage`).

## HTTP API (`/api/v1/modules`)

| Method | Path | Permission | Description |
| --- | --- | --- | --- |
| GET | `/api/v1/modules/automation?limit=50` | `system.read` | Config, rules, bounded history, trigger × action matrix. |
| PATCH | `/api/v1/modules/automation` | `system.write` | Update `enabled` / `maxHistory`. |
| GET | `/api/v1/modules/automation/matrix` | `system.read` | Trigger × action matrix and scheduled tasks. |
| POST | `/api/v1/modules/automation/rules` | `system.write` | Create and validate a rule. |
| PATCH/DELETE | `/api/v1/modules/automation/rules/{id}` | `system.write` / admin | Update or delete a rule. |
| POST | `/api/v1/modules/automation/rules/{id}/run` | `system.write` | Run a rule immediately (ignores cooldown). |
| DELETE | `/api/v1/modules/automation/history` | admin | Clear run history. |

Task and webhook target ids are checked for existence and caller access before
a rule can be saved or run.

## UI

Navigation drawer → **Modules** → **Automation Hub**: policy switch and history
cap, rule builder (trigger/action/target/cooldown), trigger × action matrix,
rule/run list, manual rule run and clear history.

## Tests

`AutomationHubModuleTest` (Robolectric): trigger/action validation, rule and
history round-trips, cooldown, matrix count, depth/dedupe limits.
