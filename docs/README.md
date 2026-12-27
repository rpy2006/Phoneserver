# PhoneServer documentation

PhoneServer is a single-module Android app (`:app`) that runs an in-process HTTP server on the device (default `:8080`), exposes file/website/WebDAV/share endpoints, provides a versioned JSON API under `/api/v1`, and can optionally run a separate ad-network server (`:8090`, off by default). There is no external backend service.

This folder is the **canonical** documentation set; the root [README](../README.md) is the short entry point.

## Navigation

- [Root README](../README.md)
- [Published documentation site](../index.html) (loads `web/data/docs.js`, regenerated from canonical Markdown by `scripts/build_docs_bundle.py`)
- [Changelog](changelog.md)
- [Repository cleanup report](CLEANUP_REPORT.md)
- [Documentation audit report](reports/documentation-audit.md)
- [Documentation verification report](reports/documentation-verification.md)

## Get started

- [Installation and platform support](getting-started/installation.md) — device, SDK, build, and run requirements.
- [Configuration](getting-started/configuration.md) — access credentials, ports, data root, CORS, rate limits, HTTPS, and sharing.
- [Email account setup](getting-started/email-setup.md) — SMTP/IMAP account values, provider presets, VPS setup, and troubleshooting.

## Architecture and features

- [Feature overview](features/overview.md) — what the app can do, including monitoring, automation and system management.
- [Architecture](architecture/overview.md) — package layout, layering, request flow, and design decisions.
- [Storage layout](architecture/storage.md) — SQLite, encrypted JSON, app-private files, and shared media.
- [Modules (Phases 1-4)](modules/README.md) — Photo Backup, Download Manager, Notification Hub, Status Page, Automation Hub, Website Hosting, Media Server, Notes Server, Password Vault, Clipboard Sync, QR Manager, Database Browser.
- [Advanced Android Features — Phase 1](android-features/phase1-foreground-service.md) — foreground server service, persistent status notification, boot startup, and Android background-start limits.
- [Advanced Android Features — Phase 2](android-features/phase2-network-reconnection-transfers.md) — network change detection, bounded reconnection/backoff, and transfer notifications/actions.
- [Advanced Android Features — Phase 3](android-features/phase3-power-thermal-storage.md) — manufacturer-aware battery-optimization guidance, configurable wake-lock policy, and power/thermal/storage diagnostics.
- [Advanced Android Features — Phase 4](android-features/phase4-biometrics-qs-widgets.md) — opt-in biometric app lock with device-credential fallback, Quick Settings tile, and home-screen widgets.
- [Home-Screen Widget: Live Monitoring](android-features/home-screen-widget.md) — 2×2/4×2/4×4 layouts, real RAM and network graphs, IP/dashboard controls, and hosted-website links.
- [Admin Panel 2.0](admin-panel.md) — secure `/admin` dashboard, real-data sections, command palette, and redacted audit views.
- [GitHub Repository Hosting](features/github-hosting.md) — import, detect, build and serve GitHub repositories; runtime compatibility, lifecycle and security model.
- [Server Watchdog](features/watchdog.md) — health monitoring, automatic recovery, dashboard and notifications.
- [Process Manager](features/process-manager.md) — PhoneServer-owned services, workers, task controls and history.
- [Resource Monitor](features/resource-monitor.md) — CPU/RAM/storage/battery/network metrics, charts and threshold alerts.
- [Mail client](features/mail.md) — external SMTP/IMAP integration, local cache, and API surface.
- [Ad Network Manager](features/ad-network.md) — opt-in ad server, accounts, campaigns, creatives, counting, and billing.
- [Phase 8 backup/import/export](features/phase8-backup-import-export.md) — encrypted backup packages, validation, restore, config import/export, recovery, rollback.
- [Remote access and management](features/remote-access.md) — enable switch, HTTPS, QR pairing, roles, device monitoring, audit and file controls.
- [Advanced Networking](advanced-networking/README.md) — incremental network overview, remote access, diagnostics, proxy/tunnels and access controls.
- [Tailscale Remote Access](advanced-networking/tailscale-links.md) — recommended tailnet links for the server, hosted websites and file shares from another device.
- [ngrok Public Access](advanced-networking/ngrok-tunnel.md) — optional public HTTPS links for hosted websites and file shares.
- [Advanced Security Center](security-center/README.md) — Phases 1-9 implementation reports and endpoint authorization history.
- [Advanced File Management](file-management/advanced-file-management.md) — recycle bin, previews, versioning, deduplication, sync and verification checklist ([manual verification](file-management/manual-verification-checklist.md)).
- [Backup and Disaster Recovery 2.0](backup-recovery/phase1-hardening-report.md) — Phase 1 atomicity/concurrency/scheduling hardening and [verification](backup-recovery/PHASE1_VERIFICATION.md).
- [Remote restart](features/remote-restart.md), [Scheduled maintenance](features/scheduled-maintenance.md), [Server health score](features/server-health-score.md).

## API reference

- [HTTP API](api/http-api.md) — file, website, stats, auth, WebDAV, sharing, tokens, and system routes.
- [Data and storage API](api/data-api.md) — `/api/v1` JSON API for projects, databases, files, backups, tokens, mail, and `/system/*` management.
- [Hosting API](api/hosting-api.md) — authenticated `/api/v1/hosting` endpoints, permissions and redacted deployment objects.
- [Remote access API](api/remote-api.md) — `/api/v1/remote` login, pairing, RBAC, devices, files, audit and settings endpoints.
- [MCP server](api/mcp-server.md) — authenticated Model Context Protocol endpoint, read-only tools, confirmation-gated write tools and developer activity log.
- [OpenAPI document](api/openapi.json) — machine-readable description of the `/api/v1` surface, including remote management and system management.

## Security and development

- [Security overview](security/overview.md) — current controls and deployment guidance.
- [Security audit](security/audit.md) — findings, fixes, and regression notes.
- [Phase 9 authorization matrix](security/phase9-endpoint-authorization-matrix.md) — endpoint-family evidence and remaining verification gaps.
- [Testing](development/testing.md) — commands, test layout, and manual checks.
- [Phase 11 report](development/PHASE11_REPORT.md) — production-readiness implementation, verification evidence and limits.
- [Startup investigation](development/BUG_REPORT.md) — unresolved startup process-death triage.
- [Startup fixes](development/FIX_REPORT.md) — applied changes and verification status.
- [Startup test evidence](development/TEST_REPORT.md) — build, unit-test, and on-device evidence.
