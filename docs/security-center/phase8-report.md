# Phase 8 implementation report — file-access audit, redaction and export

Date: 2026-12-19
Status: implemented, built and tested.

## Scope

`AccessLogEntry` recorded the HTTP request but not what file was touched, which
operation was attempted, or whether it was allowed. File activity existed in
remote-audit entries, but there was no single, exportable view that answered
who acted, on which file, with which operation, with what result and why. This
phase adds that view by enriching the existing access log and building redacted
reports from the existing stores. It adds no new audit system, store, or
authorization path.

## Delivered code

| File | Change |
|---|---|
| `data/security/AccessLogEntry.java` | New `operation`, `filePath`, `result` and `reason` fields with backward-compatible `toJson()`/`fromJson()`. Empty for ordinary requests. |
| `data/security/FileAccessAudit.java` | New helper that maps real routes/methods to stable operation names, extracts a file name without echoing credentials, and decorates an access entry with the audit tuple. All values pass through `SystemLogSanitizer` and are length-bounded. |
| `network/http/SimpleHttpServer.java` | Centralized `logAccess()` now writes one enriched entry for file routes. File auditing is always on (a security control); the ordinary access log still follows `accessLogEnabled`. Covers legacy `/files/*`, `/api/upload*`, `/api/browse|delete|rename|mkdir`, `/api/versions`, WebDAV `/dav/*`, shares `/s/*` and `/api/v1/remote/files/*`. |
| `data/security/AuditRedactionProfile.java` | Deny-by-default field whitelist per source (access/event/remote audit). Drops secret fields, strips query strings from paths, sanitizes credential-shaped text, and rejects raw ciphertext markers. |
| `data/security/AuditExportService.java` | Builds a report from `AccessLogStore`, `SecurityEventStore` and `RemoteAuditStore`, splits file operations from ordinary traffic, includes summary counts, writes redacted JSON to app-private storage, keeps at most 10 reports. |
| `data/security/SecurityPaths.java` | New restricted `audit-exports/` directory. |
| `ui/security/AuditReportsActivity.java` + layout, manifest, ASC row | New **Audit Reports** screen: live summary of recorded evidence, recent generated reports, and a **Generate** action. |

## Security properties

- Audit tuples are derived from real request outcomes (`responseStatus`,
  blocked flag), not from self-reported success. Denials record a reason such
  as "authorization denied" or "request was blocked".
- Query strings are never persisted as the file path. Credential keys
  (`pw`, `password`, `token`, `api_key`, `secret`, `signature`) are ignored, and
  values are sanitized again before storage.
- Exports use a whitelist: an unknown field added to a store later cannot leak
  into a report. Tokens, secrets and ciphertext markers are dropped or
  redacted. Reports contain no plaintext credentials or session tokens.
- Reports stay in app-private storage with owner-only permissions; no new
  export endpoint or network surface is added.
- Existing controls, stores and permissions are unchanged. The access log is
  still configurable for ordinary traffic; only file-access auditing is
  always-on.

## Tests

New: `FileAccessAuditTest` (tuple contents, denial reason, credentials in the
target never persisted, route/method mapping), `AuditRedactionProfileTest`
(secret and unknown-field drop, query stripping, credential sanitization,
ciphertext marker drop), `AuditExportServiceTest` (multi-store aggregation and
summary counts, no secret in serialized report, restricted app-private file
write and listing), `AuditReportsActivityTest` (screen renders without exposing
secret material).

Verification: `compileDebugJavaWithJavac`, `testDebugUnitTest` and
`assembleDebug` — **589 tests, 205 host-skipped, 0 failures, 0 errors**; debug
APK assembled.

## Follow-ups

Manual on-device verification of the Audit Reports screen and a real
list/download/upload/delete flow is still pending. `lintDebug` remains on its
pre-existing baseline (16 errors, 2422 warnings), unchanged by this phase.
