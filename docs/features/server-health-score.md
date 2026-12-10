# Server Health Score

## Overview

The Server Health Score dashboard gives PhoneServer a 0-100 health score based on real local metrics already collected by existing subsystems. It is a read-only diagnostic view: it does not change server configuration and does not add a `/admin` route.

## Score

- Overall score: **0-100**
- Status labels:
  - **Excellent**: 90-100
  - **Good**: 75-89
  - **Fair**: 55-74
  - **Poor**: 35-54
  - **Critical**: 0-34

The score is weighted across 7 categories (total weight 100):

| Category | Weight | Source |
|---|---:|---|
| Availability | 20 | Watchdog state + server running/desired state |
| Storage capacity | 15 | Resource monitor sample / device storage stats |
| Memory pressure | 15 | Resource monitor sample / device RAM stats |
| API error rate | 15 | `ServerStats` request/error counters |
| Backup status | 15 | Backup schedule state + maintenance backup verification history |
| Security warnings | 10 | `SecurityEventStore` events (last 24h) |
| Service failures | 10 | Watchdog history/state + relevant system error events |

## Calculation logic

Each category produces:

- `score` (0-100)
- `available` flag
- measured value
- detail text
- recommendation (when action is needed)
- navigation target for the relevant screen

Overall score:

- Each category contributes `round(categoryScore * weight / 100)`.
- **Missing data is not treated as healthy.** Unavailable categories contribute 0 points but keep their weight in the 100-point denominator.
- The UI shows `availableWeight/maxWeight` so missing data is transparent.

This avoids inflated scores when a metric cannot be read.

## Category rules (current implementation)

### Availability (20)
- Healthy running server + healthy watchdog state: 100.
- Running but watchdog idle/disabled/unknown: reduced score (not fully trusted).
- Recovering/waiting retry: 45.
- Unhealthy: 25.
- Recovery failed: 10.
- Stopped while desired running: 10.
- Intentionally stopped (not desired): 70 (not failed, but not serving).
- No availability signal at all: unavailable.

### Storage capacity (15)
Uses latest `ResourceSample` (or fresh sample if none):
- >=30% free: 100
- 20-29% free: 85
- 15-19% free: 70
- 10-14% free: 50
- 5-9% free: 25
- <5% free: 5
- <100 MB free absolute: capped to 10

Unavailable if storage total cannot be read.

### Memory pressure (15)
- <70% used: 100
- 70-79%: 80
- 80-89%: 55
- 90-94%: 30
- >=95%: 10

Unavailable if RAM total cannot be read.

### API error rate (15)
Uses `ServerStats` process counters:
- No requests recorded: 100 (available, reported as "No requests yet").
- Otherwise based on total error rate and 5xx/server-error rate:
  - <=0.5% server errors and <=1% total errors: 100
  - <=1% / <=3%: 85
  - <=3% / <=8%: 65
  - <=8% / <=15%: 40
  - worse: 15

Details include total requests, errors, server errors, blocked requests, and average latency.

### Backup status (15)
Uses `BackupScheduleStore` and maintenance history (`verify_backups`):
- No projects: 100 (no project backup required yet).
- No schedule/run/verification signal: unavailable.
- Auto backup disabled: capped.
- No recorded run: low score.
- Recent successful run inside expected interval: high score.
- Old run / failures / failed verification: reduced score.

Unavailable when there is no real backup signal to evaluate.

### Security warnings (10)
Uses `SecurityEventStore` events in the last 24 hours:
- 0 events: 100.
- Score reduced by high/medium warnings, auth failures, and blocked/rate-limited events.

Readable empty store is treated as available (real signal: no recent warnings).

### Service failures (10)
Uses `WatchdogState`, `WatchdogHistoryStore` (24h), and relevant `SystemEventStore` errors (24h):
- Recent health failures, failed recoveries, and related system errors reduce score.
- `recovery_failed` / `unhealthy` / `recovering` states cap the score.
- No watchdog/system failure signal: unavailable.

## Recommendations

Recommendations are generated from categories that are unavailable or below healthy threshold (<70):

- Critical: score < 35
- Warning: score < 70 or missing data
- Info: healthy/no action

Each recommendation includes a direct action button to the relevant screen:

- Watchdog -> `WatchdogDashboardActivity`
- Resource/Storage/Memory -> `ResourceMonitorActivity` or `ProcessManagerActivity` / `MaintenanceActivity` depending on issue
- Backup -> `BackupScheduleActivity`
- Security -> `SecurityCenterActivity`
- API/System issues -> `SystemManagementActivity` / `MaintenanceActivity`

## History and trends

- Scores are stored in encrypted JSON: `files/system/health-score-history.json`.
- History is bounded to 120 entries.
- Dashboard shows:
  - recent score cards/bars
  - recent history entries
  - trend delta against an earlier recorded snapshot (daily/weekly use recorded snapshots; no fake backfill)

The dashboard auto-refreshes every 30 seconds only while visible. It also records a snapshot when refreshed/opened. No background polling service was added.

## UI

- Java/XML activity: `HealthScoreActivity`
- Circular indicator: custom `ScoreRingView` (no chart library)
- Category cards with score bars, current metrics, and action buttons
- Recommendations list with severity and navigation
- History/trend section
- Linked from System Management screen (`Health score` button)

## Limitations

- API error metrics are process-lifetime counters from `ServerStats` (reset when process stats reset); they are real but not persistent across process restarts.
- Backup "latest backup" is inferred from backup schedule state and maintenance verification history; there is no single global backup-record query API in `BackupManager`.
- Security score uses recent security-event volume/severity heuristics; it is not a full vulnerability scanner.
- Health history is recorded when the dashboard is opened/refreshed (and can be extended by callers); it does not run constant background monitoring.
- Missing metrics reduce the score because missing data is not considered healthy; this is intentional.
