# Documentation Audit

Date: 2026-12-23  
Repository: `/tmp/Phoneserver` (default branch inspected: `main`, `5c1b911`)  
Scope: source-code-driven audit of canonical Markdown docs, root README, published/bundled doc copies, and route/config/security claims.

## Method

- Inspected repository structure, build/config files, manifest, HTTP handlers, storage/security/data classes, and docs.
- Cross-checked doc claims against code/config where practical (`app/build.gradle`, `build.gradle`, `gradle/wrapper/gradle-wrapper.properties`, `AndroidManifest.xml`, `SimpleHttpServer.java`, `DataApi.java`, `ModulesApi.java`, `RemoteApi.java`, `PairingApi.java`, `WebDavHandler.java`, `ZeroTrustPipeline.java`, `TokenPolicy.java`, `StorageLayout.java`).
- Ran local Markdown link validation: `python3 scripts/check_docs.py`.
- Did **not** run Gradle/Android tests in this audit pass (no device/emulator claim; see verification report).

## Files inspected (primary)

### Build / config / entry points
- `README.md`, `build.gradle`, `settings.gradle`, `gradle.properties`, `gradle/wrapper/gradle-wrapper.properties`
- `app/build.gradle`, `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/yadaventerprise/phoneserver/service/ServerService.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/SimpleHttpServer.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/DataApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/ModulesApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/RemoteApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/PairingApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/WebDavHandler.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/ZeroTrustPipeline.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/DeveloperApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/security/TokenPolicy.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/data/storage/StorageLayout.java`

### Canonical docs (all `docs/**/*.md` present; key files reviewed in detail)
- `docs/README.md`, `docs/CLEANUP_REPORT.md`, `docs/changelog.md`
- API: `docs/api/http-api.md`, `docs/api/data-api.md`, `docs/api/remote-api.md`, `docs/api/mcp-server.md`, `docs/api/openapi.json`
- Architecture: `docs/architecture/overview.md`, `docs/architecture/storage.md`
- Getting started: `docs/getting-started/installation.md`, `docs/getting-started/configuration.md`, `docs/getting-started/email-setup.md`
- Security: `docs/security/overview.md`, `docs/security/audit.md`, `docs/security/phase9-endpoint-authorization-matrix.md`, `docs/security-center/*`
- Features/modules: `docs/features/*`, `docs/modules/*`, `docs/advanced-networking/*`, `docs/file-management/*`, `docs/backup-recovery/*`
- Development/history: `docs/development/*`

### Published/bundled copies
- `index.html`, `web/data/docs.js`
- `app/src/main/assets/docs/*` (flat in-app bundle)
- `app/src/main/assets/website/*`

## Documentation coverage

| Area | Canonical docs | Coverage status | Notes |
|---|---|---|---|
| Project overview / quick start | `README.md`, `docs/README.md` | Good | Needed module/report index links and latest verified-result refresh. |
| Build/install/config | `docs/getting-started/*` | Good | Build versions match Gradle files; test-count claims were inconsistent across docs. |
| Architecture/storage | `docs/architecture/*` | Partial | Core overview/storage present; no separate request-lifecycle/system-design docs (not required to add duplicates). |
| HTTP/Data/Remote/MCP APIs | `docs/api/*` | Partial | Main routes documented; `http-api.md` missed chunked upload endpoints and modules/status-page/public-site details; OpenAPI coverage not fully audited. |
| Feature modules (Phase 1-4 expansion) | `docs/modules/*` | Good | Module docs exist for all 12 modules; root/docs indexes did not link modules. |
| Security | `docs/security/*`, `docs/security-center/*` | Partial/Good | Strong internal security-center reports; top-level security overview/audit had stale test counts and some wording drift. |
| Advanced networking | `docs/advanced-networking/*` | Good | Dedicated folder with stage reports and API reference. |
| Testing/reports | `docs/development/*`, reports missing | Partial | Historical reports exist; required `docs/reports/` audit/verification reports were missing (added). |
| Published docs bundle | `web/data/docs.js`, `app/src/main/assets/docs/*` | Risky | Flat/generated copies are not the same as canonical `docs/`; drift risk is high. |

## Implementation status matrix (source-evidenced)

Classification: **Implemented and verified** = code present and included in the latest documented automated test/build run; **Implemented, partially verified** = code present, specific behavior not covered by dedicated automated tests on this host; **Experimental/limited** = constrained by build/platform or optional configuration; **Unable to verify on this host** = DB-backed Robolectric suites skipped on Linux/aarch64; **Not implemented** = no main-server route found despite older docs.

| Area | Status | Evidence / limitation |
|---|---|---|
| Main HTTP server, TLS listener, WebDAV, share links, file API | Implemented, partially verified | `SimpleHttpServer`, `WebDavHandler`, `ShareHandler`, `TlsContextFactory`; security regression tests exist, full HTTP integration on device not run here. |
| `/api/v1` data platform (projects, DB, files, backups, tokens) | Implemented, partially verified | `DataApi`, `DatabaseManager`, `BackupManager`; DB-backed Robolectric suites skipped on Linux/aarch64. |
| Remote access/pairing/RBAC/sessions | Implemented, partially verified | `RemoteApi`, `PairingApi`, `data/remote/*`, `RemoteSessionGuard`; HTTPS required for non-loopback when configured. |
| Security Center / Zero-Trust preflight | Implemented, partially verified | `ZeroTrustPipeline`, `TokenPolicy`, `IntrusionDetector`, `SecurityEventStore`, `docs/security-center/*`. |
| Watchdog, Process Manager, Resource Monitor, maintenance | Implemented, partially verified | `service/*`, `data/watchdog/*`, `data/process/*`, `data/monitor/*`. |
| Mail client (SMTP/IMAP) | Implemented, partially verified | `MailApi`, `mail/*`, `data/mail/*`; external live mail verification not performed. |
| Ad Network Manager (`:8090`) | Implemented, partially verified | `ads/AdHttpServer`, `AdApi`, `AdDelivery`; separate auth system/server, no TLS of its own. |
| On-device AI / LLM bridge | Implemented/limited | `ai/LlmEngine`, `app/src/main/jniLibs/arm64-v8a/libllama_bridge.so`; only `arm64-v8a` bundled, GGUF model managed in app. |
| Developer Platform / MCP | Implemented, partially verified | `DeveloperApi`, `McpApi`, `data/mcp/*`; OAuth2/marketplace not implemented (documented as future phases). |
| Expansion modules (12, Phases 1-4) | Implemented, partially verified | `ModulesApi`, `data/modules/*`, `ui/modules/*`, per-module docs; module state in encrypted app-private JSON. |
| Backup & DR 2.0 Phase 2 | Unable to verify on this host | DB-backed backup suites skipped on Linux/aarch64 (per `docs/backup-recovery/*`). |
| Browser admin console `/api/v1/admin/*` | Not implemented | No such main-server routes in `DataApi`/`SimpleHttpServer`; older doc claims corrected. |

## Security controls (source evidence)

| Control | Implementation | Actual behavior / limitation |
|---|---|---|
| Auth (legacy/file/WebDAV) | `SimpleHttpServer.isAuthorizedForFiles`, `CredentialVerifier`, `ContentStore` | Access password (`X-Auth-Password`, Basic) or bearer token with `files.read`/`files.write`; legacy `?pw=` opt-in; requires remote-access switch. When no password is set, the legacy password path is open — keep remote access off or set a password/token. |
| Auth (`/api/v1`) | `DataApi.authenticate`, `TokenStore`, `TokenPolicyStore`, `MfaGate` | Bearer token (SHA-256 hash only) with permissions/scope/expiry/rate/quota/concurrency, or admin password (MFA when enabled); anonymous password-admin refused when no password configured. |
| Remote sessions | `RemoteApi`, `RemoteSessionStore`, `RemoteSessionGuard`, `TrustedDeviceService` | Hashed session tokens in JSON; owner-approved pairing; revoke ends device sessions and records security events; HTTPS required for non-loopback when configured. |
| Zero-trust preflight | `ZeroTrustPipeline` | IP block, traversal rejection, remote-access/HTTPS/pairing switches, denial audit events. |
| Secrets at rest | `SecuritySecretStore`/`SecretBox` (Keystore AES/GCM), `ModuleSecretBox`, `BackupCrypto` (PBKDF2+AES-GCM), `TokenUtil.hash` | Access password, module secrets, backup encryption and token/session hashes; host fallback only in test contexts. |
| Request/path/SQL safety | `SimpleHttpServer` limits, `PathGuard`, `SqlGuard`, `SystemLogSanitizer` | Header/body/concurrency caps, path containment, SQL guard, log sanitization. |
| Rate limiting / CORS | `RateLimiter`, `DataApi` OPTIONS/CORS, per-token quotas/concurrency | In-memory fixed-window limits (process lifetime), per-IP + per-token; no persistent distributed limit. |
| Ad server isolation | `AdHttpServer`, `AdSecurity`, strict CSP | Separate port/auth/dashboard; no TLS on its own; expose only on trusted network or behind TLS proxy. |

No claim is made that PhoneServer is penetration-tested or production-certified.

## Findings (concrete)

### 1. Missing required audit reports
- `docs/reports/` did not exist.
- Required by audit prompt: `docs/reports/documentation-audit.md`, `docs/reports/documentation-verification.md`.

### 2. Modules docs were orphaned from indexes
- `docs/modules/README.md` and all 12 module docs exist (including Phase 4 `qr-manager.md`, `database-browser.md`).
- Neither root `README.md` nor `docs/README.md` linked `docs/modules/`.

### 3. Stale/conflicting verification claims
- `README.md` reported `619` tests / `230` skipped (older than Phase 4).
- `docs/security/overview.md` reported `157` tests / `50` skipped; `docs/security/audit.md` reported `315` tests / `171` skipped; `docs/architecture/overview.md` reported `315` tests / `171` skipped.
- `docs/CLEANUP_REPORT.md` reported `315` tests / `171` skipped (historical cleanup snapshot).
- Latest documented Phase 4 verification (conversation checkpoint + commit `5c1b911` context): `716` tests, `237` skipped, `0` failures, `0` errors, `lintDebug` 0 errors, debug APK SHA-256 `7abc170bddeb3acc2629c0d94189c5bd021bec26ced32ce9c78af9a40193e455`.

### 4. API documentation gaps
- `docs/api/http-api.md` documented `POST /api/upload?path=` but omitted chunked upload endpoints present in `SimpleHttpServer.java`: `POST /api/upload/session`, `GET /api/upload/status`, `POST|PUT /api/upload/chunk`, `POST /api/upload/complete`, `POST /api/upload/abort`.
- `docs/api/http-api.md` did not clearly document public/conditional routes handled by `SimpleHttpServer`/`ModulesApi`: `/status/page` (public when enabled), `/sites/<slug>/<asset>` and default-site `/` behavior, `/media/stream?ticket=`.
- `docs/api/http-api.md` auth table said `/api/v1` requires bearer token (too narrow). Code supports access-password admin auth and bearer tokens (`DataApi.authenticate`); remote-session bearer is accepted for `/api/v1/remote/*`.

### 5. Published/bundled docs drift risk
- Root published site (`index.html`) loads `web/data/docs.js` (embedded JS bundle), not canonical `docs/` markdown.
- In-app docs use `app/src/main/assets/docs/` flat bundle (16 md files) plus its own `index.html/docs.js/styles.css`.
- `web/data/docs.js` appeared structurally inconsistent (stray keys / escaped fragments observed during audit) and cannot be treated as a reliable mirror of canonical docs.
- There is no evidenced automated sync script for regenerating bundles from canonical `docs/`.

### 6. Historical docs are useful but can be misread as current
- `docs/CLEANUP_REPORT.md`, `docs/development/*`, `docs/security-center/*`, `docs/backup-recovery/*`, `docs/advanced-networking/stage*` are historical/status reports. They should remain, but current-state docs should not borrow stale metrics from them.

### 7. Broken links / missing files
- `python3 scripts/check_docs.py` reported `checked_md_files=74`, `errors=0` for `docs/**/*.md` + root `README.md` relative links and `web/data/docs.js` freshness/JSON validation.

## Security documentation gaps / cautions

- Docs generally state local-network/self-hosted posture; this is appropriate. Avoid “fully secure/penetration-tested/production-certified” claims (none evidenced).
- `docs/security/overview.md` needed clearer wording that anonymous `/api/v1` admin access is refused when no password is configured; token or configured password is required (matches `DataApi.authenticate`).
- Bundled/published docs may lag security fixes because they are copies; canonical docs should be treated as source of truth.
- No real secrets/credentials were found in docs during this audit pass (not a proof of absence).

## Architecture / implementation notes (evidence)

- Main listener: `SimpleHttpServer` on port `8080` (`ServerService.PORT`), optional HTTPS via `TlsContextFactory`/`HttpsConfigStore`; ad network is a separate service/port (`8090`).
- `/api/v1/*` is routed to `DataApi`, which applies `ZeroTrustPipeline` preflight, rate/concurrency/token quota checks, auth, permission checks, then dispatches to feature handlers (`NetworkApi`, `RemoteApi`, `DeveloperApi`, `AiApi`, `McpApi`, `ModulesApi`, project/mail handlers).
- `/api/v1/modules/*` is handled by `ModulesApi` and inherits `DataApi` auth/rate-limit/quota/concurrency/policy checks.
- Public/semipublic non-`/api/v1` routes in `SimpleHttpServer` include `/`, `/status`, website assets, `/status/page` (module-controlled), `/sites/*`, `/media/stream?ticket=`, `/s/*` shares, `/api/pair`.
- File/WebDAV/custom `/api/*` file surface is gated by remote-access-enabled setting and file auth; custom `/api/<name>` also checks remote access + file auth.

## Required corrections applied in this pass

- Regenerated `web/data/docs.js` from canonical Markdown via `scripts/build_docs_bundle.py` (76 entries: root README + all 73 canonical docs + 2 legacy flat aliases). Added bundle freshness checks to `scripts/check_docs.py`.

- Added `docs/reports/documentation-audit.md` (this file) and `docs/reports/documentation-verification.md`.
- Added `scripts/check_docs.py` for lightweight local markdown link/empty-file validation.
- Updated `docs/README.md` and `README.md` to link modules and reports, and to clarify canonical-vs-bundled docs.
- Updated `docs/api/http-api.md` for chunked upload endpoints and public route/auth clarifications.
- Updated stale verification/test-count claims in current-state docs (`README.md`, `docs/security/overview.md`, `docs/security/audit.md`, `docs/architecture/overview.md`) to reference the latest documented Phase 4 verification, while leaving dated historical reports intact.
- Corrected `docs/getting-started/installation.md` dependency/ABI/permission claims against `app/build.gradle` and `AndroidManifest.xml` (previously claimed no runtime dependencies were added; ZXing and AndroidX are declared).
- Updated `docs/features/overview.md` to include Phase 1-4 modules.

## Remaining / follow-up

- Regenerate or formally deprecate `app/src/main/assets/docs/*` (flat in-app bundle) as a canonical mirror; `web/data/docs.js` now has a regeneration script.
- Review `docs/api/openapi.json` against actual routes (not fully audited in this pass).
- Consider consolidating overlapping website docs (`app/src/main/assets/website/*.md`) or clearly marking them as website content, not project docs.
- Historical reports intentionally retain their original dates/results; they should not be edited to pretend new verification.
