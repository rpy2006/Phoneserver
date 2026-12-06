# Changelog

## Navigation

- [Documentation index](README.md)
- [Root README](../README.md)
- [Testing](development/testing.md)

## Phase 15
- Added a native Resource Monitor dashboard for CPU, memory, storage, battery/thermal and network metrics.
- Added history charts, configurable refresh interval, threshold warnings, and bounded JSON history/settings stores.
- Added Resource Monitor navigation entry and system notification for threshold alerts.

## Phase 14
- Added a native Process Manager for PhoneServer-owned services, schedulers and scheduled tasks.
- Added process/resource cards (active processes, running tasks, app CPU, device RAM) and service controls.
- Added task search/filter, run-now/pause/resume/cancel controls, and recent execution history.
- Prevented duplicate scheduled-task execution with a running-task guard.

## Phase 13
- Added a native Server Watchdog with scheduled loopback heartbeat checks, uptime/failure tracking, and bounded automatic recovery using 5s/15s/30s/60s retries.
- Added a Watchdog dashboard with health/status, successful/failed recovery counters, recent failure history, manual health check and restart controls.
- Added watchdog settings for monitoring, automatic recovery, check interval, retry limit and failure notifications.
- Added failure, recovery-started, recovered and recovery-failed notifications.
- Persisted watchdog settings/state/history as encrypted atomic JSON under `files/system/`; recovery preserves all user data.
- Removed the bundled browser admin console and `/admin` routes; system management remains in the native app.
- Added watchdog policy/store tests and feature documentation.

## Phase 12
- Added a bundled `/admin` single-page console with responsive light/dark layouts and direct nested-route support.
- Added cookie-based admin sessions, CSRF protection, login lockout, six admin roles, permission-filtered navigation and revocable sessions.
- Added `/api/v1/admin/*` endpoints for overview, users, roles, sessions, audit, settings, sharing, security, backups, ads, mail and extensions.
- Added sanitized admin audit events and route-level authorization for every admin page.
- Added admin documentation, OpenAPI operations and regression tests.

## Phase 11
- Added real request outcome counters, latency metrics, health scoring and network sampling.
- Added redacted crash/startup diagnostics and a combined reliability report endpoint.
- Added durable auth-failure alerting controls and remote login failure ingestion.
- Added backup validation/delete hardening and a Production Readiness dashboard card.
- See [Phase 11 report](development/PHASE11_REPORT.md) for evidence and known limits.

## Phase 7
- Added opt-in remote access with an enable switch, HTTPS requirement, login lockout, role-based permissions and one-time bearer sessions.
- Added QR/code device pairing with owner approval, one-time device tokens, device monitoring with heartbeat-based metrics and staleness flags, and session revocation.
- Added remote user, role, audit, settings, server-control and file-management endpoints under `/api/v1/remote`, with sanitised audit logs and file access controls.
- Added the remote access guide, API reference, OpenAPI operations and offline documentation entries.

## Phase 6
- Added a System Management screen and `/api/v1/system/*` routes for live monitoring, automation, diagnostics, logs, maintenance and server lifecycle control.
- Added one-time and recurring scheduled tasks with bounded retries, persisted execution history and failure/recovery notifications.
- Added configurable webhook methods, headers, timeouts and attempts, with signed delivery, secret redaction and expanded event coverage.
- Added watchdog auto-restart, boot start, storage warnings, notification channels, and explicit confirmation for temporary-file cleanup.

## Phase 5
- Added external SMTP/IMAP mail accounts with TLS/STARTTLS, Android Keystore credential protection, and encrypted local mail data.
- Added Inbox/Sent/Drafts mail screens, compose with attachments, message detail, attachment sharing, and local search.
- Added mail API endpoints for account setup, connection testing, sync, send, drafts, read state, message detail, deletion, and attachment download.
- Added `mail.read` and `mail.write` token permissions.
- Added offline developer docs, an interactive API explorer, syntax-highlighted examples, searchable navigation, and an OpenAPI document.
- Added a step-by-step email setup guide for app accounts, common providers, VPS mail servers, and troubleshooting.

## Phase 4
- Added ad network dashboard, campaigns, sites, placements, geography, experiments, payouts, conversions, and SMTP summary settings.
- Added ad server documentation and offline dashboard assets.

## Phase 3
- Added HTTPS/pairing, WebDAV, sharing, tokens, scheduled tasks, webhooks, and security center.

## Phase 2
- Added projects, databases, files, backups, CORS, rate limiting, path safety, and the `/api/v1` JSON API.
