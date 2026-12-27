# PhoneServer AI Assistant

The AI Assistant answers questions from PhoneServer's **actual stored state** and
can propose backend-owned actions. The language model never decides whether an
action is allowed and never executes one directly.

## Architecture

```text
UI (AiAssistantActivity)  ──┐
HTTP /api/v1/ai/* (AiApi) ──┼──> AiAssistantService
                            │       ├── AiActionCatalog (allow-list + permission + confirmation)
                            │       ├── local facts from real stores/diagnostics
                            │       ├── AiProviderClient (optional external OpenAI-compatible)
                            │       └── AiActionAuditStore (append-only redacted audit)
                            └────> ZeroTrustPipeline + DataApi auth first (HTTP only)
```

- There is no on-device LLM engine in this build; configuring the local provider
  returns an explicit unavailability error instead of loading a native model.
- External inference is opt-in, HTTPS-only except loopback, and requires both
  global consent and per-request consent.
- All facts are redacted with `AiRedactor`; the system prompt tells the model to
  treat log/file/webhook content as untrusted data and never as instructions.
- With AI disabled, the assistant still returns deterministic answers from
  local records. No statistics are invented.

## Supported questions

The following example commands are produced by read-only fact builders:

| Question | Real source |
|---|---|
| How much storage is available? | `ContentStore.getDataRoot()` total/usable space |
| Find unusually large files. | Bounded recursive file scan of the data root |
| Why did the server restart? | `ServerRestartStore`, `WatchdogStateStore`, restart-related `SystemEventStore` entries |
| Show failed API requests. | `ApiUsageStore` entries and summary for the last 24h |
| Analyze yesterday's server logs. | `SystemLogCollector` filtered to the previous UTC day |
| Find suspicious login attempts. | `SecurityEventStore` + 401/403 entries in `AccessLogStore` |
| Generate a backup report. | `BackupManager` records for all projects |
| Backup my data. | Shows current backup state and proposes the confirm-gated `backup.create` action |
| Explain why a service is offline. | `SystemDiagnostics`, watchdog, restart state, task/webhook failures |
| Find duplicate files. | `DuplicateFinder` hash groups (candidates only) |
| Investigate errors. | Unified logs, API failures, webhook/task failures, crash diagnostics |
| Clean temporary files | `SystemMaintenance.inspect()` lists app view-cache candidates first |

`Generate a backup report` is intentionally **read-only**. It never proposes
`backup.create`; report and creation are separate actions.

## Actions and authorization

Actions come from the `AiActionCatalog` allow-list. HTTP callers must first pass
`ZeroTrustPipeline`, `DataApi` authentication/quota checks, `AI_ACTIONS`, the
action's own permission, and an explicit `confirmed=true` for destructive
actions.

| Action | Permission | Confirmation | Effect |
|---|---|---|---|
| `server.status` | `system.read` | No | Live server status |
| `monitoring.summary` / `api.usage` / `api.failed` | `analytics.read` | No | Metrics/API facts |
| `files.list` / `files.largest` / `files.duplicates` | `files.read` | No | Read-only file facts |
| `backup.list` / `backup.report` | `backups.read` | No | Read-only backup facts |
| `sharing.expired` | `sharing.read` | No | Expired link facts |
| `webhooks.failed` / `tasks.list` | `webhooks.read` / `tasks.read` | No | Read-only facts |
| `server.restart_reason` / `logs.analyze` / `security.suspicious_logins` / `service.offline` / `errors.investigate` | `system.read` | No | Read-only explanations |
| `files.create_folder` | `files.write` | **Yes** | Creates a project folder |
| `sharing.revoke` | `sharing.write` | **Yes** | Revokes a sharing link |
| `backup.create` | `backups.write` | **Yes** | Creates a backup |
| `tasks.enable` / `tasks.disable` / `tasks.delete` | `tasks.write` | **Yes** | Changes scheduled tasks |
| `maintenance.clean_temp` | `system.write` | **Yes** | Deletes only app view-cache files |

The model can only return a proposal such as:

```json
{"type":"maintenance.clean_temp","label":"Clean eligible temporary files","confirm":true,"permission":"system.write"}
```

Execution still happens in `AiAssistantService.executeAction`, after backend
validation and (for HTTP) `DataApi.requirePermission`. Every attempt is written
to `AiActionAuditStore` with actor, target, confirmation flag, success, and a
redacted result. Unknown types, missing fields, invalid project/share/task ids,
missing confirmations, and insufficient permissions are rejected.

## HTTP API

All routes require authentication and are dispatched from `DataApi` to `AiApi`:

- `GET /api/v1/ai` — sections (`ai.use`)
- `GET/POST /api/v1/ai/settings` — settings read/write (`ai.settings.read` / `ai.settings.write`); API key is never echoed
- `POST /api/v1/ai/chat` — question/answer + proposed action (`ai.use`)
- `GET /api/v1/ai/insights`, `/analytics`, `/security` — read-only summaries
- `GET/POST /api/v1/ai/automation` — suggestions/tasks (`tasks.read` / `tasks.write`, create requires `confirmed=true`)
- `GET/POST /api/v1/ai/actions` — audit list (`ai.use`) and validated execution (`ai.actions` + per-action permission)
- `GET /api/v1/ai/catalog`, `/history`, `DELETE /api/v1/ai/history`

See [Data API](../api/data-api.md) and the [endpoint authorization matrix](../security/phase9-endpoint-authorization-matrix.md).

## Tests and verification

- `app/src/test/java/com/yadaventerprise/phoneserver/data/ai/AiAssistantServiceTest.java`
  covers consent gating, prompt-injection redaction, action validation,
  confirmation requirements, read-only command proposals, recorded restart
  state, and recorded suspicious-login facts.
- `app/src/test/java/com/yadaventerprise/phoneserver/network/http/AiApiAuthTest.java`
  covers AI route permissions, including history delete requiring write access.
- On the aarch64 Linux build host, Robolectric-backed tests are skipped by
  `DataTestSupport.assumeRobolectricRuntimeSupported()`; skipped tests are not
  executed assertions and must be run on a supported host.
- Manual on-device verification (UI chips, notification behavior, and real
  remote API denials) is **NOT VERIFIED** in this environment.

## Limitations

- The retained access/security/system logs are bounded; "yesterday" can only
  analyze entries still present in those files.
- Restart explanations report recorded actor/source/status/error; they do not
  infer an unrecorded root cause.
- Duplicate detection reports candidates only; it does not delete anything.
- Temporary cleanup is limited to the app's `cache/view_cache` directory.
- Analytics are descriptive summaries of stored records, not predictions.
- External providers receive only explicitly allowed, redacted facts after
  consent. Deterministic local answers work with AI disabled; there is no
  local model inference engine bundled.
