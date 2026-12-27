# Feature overview

PhoneServer is one Android application (`:app`) with several cooperating subsystems. All network servers are in-process; there is no backend service.

## Navigation

- [Documentation index](../README.md)
- [Installation](../getting-started/installation.md)
- [Architecture](../architecture/overview.md)
- [HTTP API](../api/http-api.md)
- [Data API](../api/data-api.md)

## Local HTTP server

The main server is started by `ServerService` and listens on `8080` by default. It serves:

- the uploaded website from `files/website/` at `/` and `/index.html`;
- file browse, download, upload, create, rename, and delete routes;
- JSON status, statistics, usage, and endpoint activity;
- user-defined JSON endpoints under `/api/<name>`;
- WebDAV, share links, token management, and system configuration routes;
- the `/api/v1` data API and `/api/v1/mail` mail API.

See [HTTP API](../api/http-api.md) and [Data and storage API](../api/data-api.md).

## HTTPS and remote access

An optional HTTPS listener runs on `8443` by default and can be configured with a generated self-signed certificate or a CA-signed certificate. Remote access is controlled by app settings. A public/tunnel URL must be an HTTPS origin and is used for share links; browsers reject the generated self-signed certificate, so local links remain on HTTP unless a trusted certificate or public origin is configured.

See [Configuration](../getting-started/configuration.md) and [Security overview](../security/overview.md).

The Phase 7 remote access surface adds opt-in remote management under `/api/v1/remote`: HTTPS-gated login, QR/code pairing with owner approval, roles and permissions, multi-device monitoring with heartbeat-based metrics and staleness flags, a sanitised audit log, controlled file access and session revocation. See [Remote access and management](remote-access.md) and the [remote API](../api/remote-api.md).

## Client mode

The app can connect to another PhoneServer instance, list its shared files, and download or upload through the same HTTP API. Pairing and remote credentials are handled in the UI and stored in app-private preferences/database records.

## Data platform

The `/api/v1` API exposes projects, databases, files, backups, tokens, usage statistics, scheduled tasks, webhooks, sharing, and security configuration. Data is stored in app-private SQLite and JSON files; uploaded media is written to shared storage and indexed with `MediaScannerConnection`.

See [Storage layout](../architecture/storage.md).

## Modules (Phases 1-4)

The Modules hub (`/api/v1/modules/*`, authenticated) provides additive features that reuse existing storage/auth/network foundations:

- Photo Backup, Download Manager, Notification Hub, Status Page
- Automation Hub, Website Hosting, Media Server
- GitHub Repository Hosting with detection, encrypted GitHub credentials, lifecycle recovery, and static publishing through `/sites/{slug}/` — see [GitHub Repository Hosting](github-hosting.md).
- Notes Server, Password Vault, Clipboard Sync
- QR Manager, Database Browser

Module state is stored as app-private JSON under `<filesDir>/modules/` (sensitive values encrypted via the module secret box where applicable). Reads generally require `system.read`, writes `system.write`, and destructive actions require admin. See [Modules docs](../modules/README.md).

Public module-related routes served by the main server: `/status/page` (when enabled) and `/sites/<slug>/...` for hosted website content (subject to site visibility), plus signed `/media/stream?ticket=...` URLs for media playback.

## System management

The **System Management** screen and `/api/v1/system/*` routes report live server
and resource state, schedule automation, run diagnostics, inspect a unified
system log, verify backups, clean only app view-cache files, and start/stop the
foreground server. Monitoring uses real `ServerStats`, `DeviceStats`, storage and
uptime values; app CPU is explicitly reported as app-process CPU because Android
does not expose system-wide CPU without elevated privileges.

The [Server Watchdog](watchdog.md) adds heartbeat health checks, bounded automatic recovery (5s/15s/30s/60s retries), failure/recovery notifications, and a native dashboard with history and manual controls.

The [Process Manager](process-manager.md) shows PhoneServer-owned services/schedulers, app CPU/RAM, and scheduled task controls (run now, pause/resume, cancel) with execution history.

The [Resource Monitor](resource-monitor.md) shows live CPU/memory/storage/battery/network metrics with history charts, configurable refresh, and threshold notifications.

Notification channels cover server failures/recovery, task results, low storage
and maintenance completion. Watchdog auto-restart and boot start honor Android
background limits and are stored in app-private JSON. See
[Data API](../api/data-api.md#system-management-systemread-or-admin) for the API.

## Mail

The mail feature is a client for an external SMTP/IMAP provider. It supports multiple accounts, TLS/STARTTLS, password/app-password login, inbox/sent/drafts folders, attachments, local search, and a REST API. It does not publish SMTP or IMAP ports.

See [Email setup](../getting-started/email-setup.md) and [Mail client](../features/mail.md).

## Ad Network Manager

The ad network is an optional, separate server on `8090`. It is off by default. When enabled it maintains its own accounts, campaigns, sites, placements, creatives, targeting, impression/click counting, fraud checks, and payout ledger in encrypted JSON.

See [Ad Network Manager](ad-network.md).

## On-device AI and AI Assistant

`ChatFragment` and `LlmEngine` provide a small on-device chat surface backed by the bundled `llama_bridge` native library and a GGUF model managed by `ModelStore`. If the native library is unavailable, the UI reports that chat/LLM features are disabled. The build currently bundles only the `arm64-v8a` native library.

The **AI Assistant** builds on this integration to answer questions from real
PhoneServer state (storage, large/duplicate files, restart history, API
failures, retained logs, suspicious logins, backups, offline services and error
signals). It can propose backend-owned actions, but authorization and execution
stay in `DataApi`/`AiAssistantService`; destructive actions require explicit
confirmation and are audited. See [PhoneServer AI Assistant](ai-assistant.md).

## Developer Platform and MCP server

Developer Platform 2.0 is being delivered in phases. Phase 1 adds an
authenticated MCP Streamable-HTTP endpoint at `POST /api/v1/mcp`. Seven
read-only tools expose recorded server status, storage usage, indexed file
metadata, API usage, backup inventory and redacted security events. Each tool
is checked against the calling token's permissions and project scope. Two
mutating tools are hidden behind an administrator opt-in and additionally
require an action-specific write permission plus a one-use confirmation
challenge. See [MCP server](../api/mcp-server.md).

Existing developer foundations — API keys, usage analytics, webhook delivery
and verification, extension manifests/approval, sandbox, bundled SDK and
`/developer/*` routes — are reused rather than duplicated. Full OAuth 2.0,
application registration, an extension marketplace, generated SDKs, API
version management, a webhook event simulator and retry manager remain later
phases.

## Offline documentation

`DeveloperDocsActivity` loads `file:///android_asset/docs/index.html`, which bundles a local docs site, search, API explorer, and OpenAPI document. The canonical Markdown sources for that content live in this `docs/` folder; the files under `app/src/main/assets/docs/` are bundled runtime copies used by the app.
