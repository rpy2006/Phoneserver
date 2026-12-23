# PhoneServer Modules

New functionality is delivered in phases alongside the existing app features. All
module state is stored as encrypted, app-private JSON under
`<filesDir>/modules/`, and all sensitive HTTP endpoints live under
`/api/v1/modules/*` so they inherit `ZeroTrustPipeline`, `DataApi` auth, token
permissions, rate limits, quotas and concurrency guards.

| Phase | Module | Docs | Status |
| --- | --- | --- | --- |
| 1 | Photo Backup | [PHOTO_BACKUP.md](PHOTO_BACKUP.md) | Implemented |
| 1 | Download Manager | [DOWNLOAD_MANAGER.md](DOWNLOAD_MANAGER.md) | Implemented |
| 1 | Notification Hub | [NOTIFICATION_HUB.md](NOTIFICATION_HUB.md) | Implemented |
| 1 | Status Page | [STATUS_PAGE.md](STATUS_PAGE.md) | Implemented |
| 2 | Automation Hub | [AUTOMATION_HUB.md](AUTOMATION_HUB.md) | Implemented |
| 2 | Website Hosting | [WEBSITE_HOSTING.md](WEBSITE_HOSTING.md) | Implemented |
| 2 | Media Server | [MEDIA_SERVER.md](MEDIA_SERVER.md) | Implemented |
| 3 | Notes Server | [NOTES_SERVER.md](NOTES_SERVER.md) | Implemented |
| 3 | Password Vault | [PASSWORD_VAULT.md](PASSWORD_VAULT.md) | Implemented |
| 3 | Clipboard Sync | [CLIPBOARD_SYNC.md](CLIPBOARD_SYNC.md) | Implemented |
| 4 | QR Manager | [qr-manager.md](qr-manager.md) | Implemented |
| 4 | Database Browser | [database-browser.md](database-browser.md) | Implemented |

Backup & Disaster Recovery 2.0 Phase 2 remains gated until DB-backed backup
suites run on a supported host/device. See [PHASE1_PLAN.md](PHASE1_PLAN.md) for
the full audit and reuse map.

## Common access rules

- Reads require `system.read` (or admin); writes require `system.write` (or
  admin); destructive operations require an admin token.
- Requests are subject to the standard `/api/v1` authentication, rate limiting,
  token quota and concurrency limits.
- No `/admin` routes, no SQL for module state, no new third-party dependencies.
- Secrets, credentials, file paths and client IPs are never written to module
  state, public status output or logs.
- UI entry point: navigation drawer → **Modules** (`Theme.PhoneServer.Home`).
