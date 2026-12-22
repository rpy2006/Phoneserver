# Status Page (Phase 1)

Aggregate uptime/health view with bounded history, manually recorded incidents,
and a self-contained forest-green light/dark HTML page at `/status/page`. The
legacy `/status` JSON liveness probe is unchanged (`server`, `status`, `time`)
and now also records a throttled uptime sample.

## Reused foundations

- `DiagnosticsCenter.collectStatus` for real health score, uptime, request/error
  counts, latency, RAM/storage and warnings.
- `DiagnosticRedactor` / `SystemLogSanitizer` for redaction.
- `ServerService`, `ServerStats`, `NotificationHubStore`, `PhotoBackupStore`.
- `ZeroTrustPipeline` applies to `/api/v1/*`; `/status/page` publishes only
  aggregate status and is toggleable (`publicVisible`).

## Status resolution

`StatusPageCollector.resolveStatus(reliabilityStatus, openIncidents)`:
- `offline` / `critical` → `outage`
- any open incident or `degraded` → `degraded`
- otherwise → `operational`

`StatusSnapshot` exposes service checks (Web server, HTTPS, Notification Hub,
Download Manager, Photo Backup), metrics and at most 10 redacted warnings. No
credentials, device paths, client IPs or raw log lines are included.

## Config & storage

`<filesDir>/modules/status-page-config.json`, `status-page-samples.json`,
`status-page-incidents.json` (encrypted JSON via `JsonStorage`).

| Setting | Range | Default |
| --- | --- | --- |
| `publicVisible` | boolean | `true` |
| `title` | ≤ 80 chars | `PhoneServer Status` |
| `refreshSeconds` | 30–600 | 60 |
| `sampleIntervalSeconds` | 60–3600 | 300 |
| `maxSamples` | 24–288 | 144 |
| `maxIncidents` | 10–100 | 50 |

`StatusPageRenderer` emits escaped HTML, a `<meta http-equiv="refresh">` tag,
the `prefers-color-scheme` palette, service rows, uptime bars and incidents.
When `publicVisible` is false, `/status/page` returns 404.

## HTTP API (`/api/v1/modules`)

| Method | Path | Permission | Description |
| --- | --- | --- | --- |
| GET | `/api/v1/modules/status` | `system.read` | Snapshot + config + samples + incidents; records a sample. |
| PATCH | `/api/v1/modules/status/config` | `system.write` | Update visibility, title and bounds. |
| POST | `/api/v1/modules/status/incidents` | `system.write` | Open incident (`title`, `detail`, `severity`); notifies hub. |
| PATCH | `/api/v1/modules/status/incidents/{id}` | `system.write` | Resolve an open incident (`{"resolved":true}`); notifies hub. |
| DELETE | `/api/v1/modules/status/history` | admin | Clear uptime samples. |

## UI

Navigation drawer → **Modules** → **Status Page**: visibility toggle, title,
refresh interval, incident creation/resolution by ID, aggregate summary.

## Tests

`StatusPageModuleTest` (Robolectric): status resolution, config clamping, sample
throttling/bounds, incident lifecycle, collector output, HTML escaping and
no-secret rendering.
