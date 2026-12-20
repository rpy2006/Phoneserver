# Phase 9 Implementation Report: Zero-trust pipeline

Status: **Implemented locally and verified by build/tests on this host**. Not pushed. Manual on-device verification pending.

## What was implemented

- Added `ZeroTrustPipeline` (`network/http/ZeroTrustPipeline.java`) as a single pre-flight decision point for sensitive HTTP surfaces.
  - Classifies surfaces: `/api/v1/*`, `/api/v1/remote/*`, legacy `/api/pair`, `/dav/*`, `/s/*`, `/api/upload*`, legacy file routes (`/api/browse`, `/api/mkdir`, `/api/delete`, `/api/rename`, `/api/versions*`, `/files/*`), other legacy `/api/*`, and public routes.
  - Applies shared exposure controls before handler auth: blocked IP deny, raw-target traversal deny (including encoded dot-dot segments), remote-file master-switch deny for file/upload/legacy-file/WebDAV surfaces, remote enabled/HTTPS/loopback transport checks for remote API and WebDAV, and pairing-disabled deny for legacy `/api/pair`.
  - Returns a stable JSON denial (`error` + `code`) and records denials in the existing `SecurityEventStore` / `RemoteAuditStore` without persisting credential material.
- Wired the gate into `SimpleHttpServer.route()` after the oversized-body check and before reverse proxy / route dispatch. Reverse-proxy path/auth denials are also recorded through the same decision recorder.
- Preserved the existing `/api/stats` scope (auth-gated but not behind the remote-file-access master switch) while applying the file-access switch to legacy file/custom API surfaces.
- Fixed privilege-graph / authorization gaps found during the Phase 9 review:
  - `/api/v1/projects/{id}/databases/{db}/query` now requires `DATABASES_WRITE` when the SQL statement is a write (uses `SqlGuard` in read mode to classify). This closes the read+unrelated-write bypass.
  - Token policy mutations (`/api/v1/tokens` and Developer API-key create/patch paths) reject admin-role assignment and sensitive permission grants (`tokens.manage`, `system.write`) unless the caller is a true admin.
  - Remote user create/patch role assignment rejects roles above the caller; non-admin callers cannot grant permissions they do not hold; device identities are not assignable role sources.
  - Mail account owner checks treat blank-owner accounts as admin-only (prevents IDOR ambiguity for ordinary tokens/sessions).
  - Resumable upload session creation rejects declared sizes above the configured max before preallocation (Data API, legacy `/api/upload/session`, WebDAV resumable PUT).
- Added tests:
  - `ZeroTrustPolicyTest` (pure JUnit, runs on this host): surface classification, SQL write detection, admin-only guards, remote role-assignment boundaries, denial JSON/code escaping.
  - `ZeroTrustPipelineTest` (Robolectric): end-to-end preflight allow/deny cases, blocked-IP coverage across surfaces, traversal forms, remote-access/remote-enabled/HTTPS/pairing switches, denial audit redaction, SQL query write bypass regression, token-admin escalation regression, blank-owner mail IDOR regression, oversized declared upload rejection.
- Adjusted `CredentialHardeningApiTest.resumableUploadRoutesAreNotAnonymousWhenPasswordIsSet` to use a fresh IP per request. The test still asserts 401 for each route; the change avoids cross-request brute-force state from turning a later auth assertion into a 403 block during full-suite runs.

## Files changed

- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/ZeroTrustPipeline.java` (new)
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/SimpleHttpServer.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/DataApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/DeveloperApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/RemoteApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/MailApi.java`
- `app/src/main/java/com/yadaventerprise/phoneserver/network/http/WebDavHandler.java`
- `app/src/test/java/com/yadaventerprise/phoneserver/network/http/ZeroTrustPolicyTest.java` (new)
- `app/src/test/java/com/yadaventerprise/phoneserver/network/http/ZeroTrustPipelineTest.java` (new)
- `app/src/test/java/com/yadaventerprise/phoneserver/network/http/CredentialHardeningApiTest.java` (test isolation fix)

## Verification

Executed on this host (aarch64 Linux; Robolectric SQLite-backed tests are host-skipped by `DataTestSupport.assumeRobolectricRuntimeSupported()` where unsupported):

```sh
ANDROID_HOME=/tmp/android-sdk ANDROID_SDK_ROOT=/tmp/android-sdk \
  bash ./gradlew compileDebugJavaWithJavac testDebugUnitTest assembleDebug --console=plain
```

Result: **BUILD SUCCESSFUL**.

- Unit tests: **613 tests, 0 failures, 0 errors, 224 skipped**.
- Debug APK assembled.
- New pure policy tests passed on this host (`ZeroTrustPolicyTest`: 5 tests, 0 failures).
- New Robolectric end-to-end tests compiled but were skipped on this aarch64 host by the existing Robolectric assumption (`ZeroTrustPipelineTest`: 19 skipped in its class run; they are included in the full-suite skipped total).

## Not run / pending

- `lintDebug` not run in this phase (known pre-existing baseline failure; final gate still pending).
- No commit/push performed for this phase.
- Manual on-device verification still pending (MFA QR/BiometricPrompt, session UX, trusted-device flows, file-management flows, advanced-networking flows, and zero-trust denial behavior on real routes).
- Remaining ASC UI gaps / final day-night forest-green polish still pending.
- The pre-flight gate centralizes exposure controls; handler-level auth/authz remains in place and still needs continued consolidation/follow-up where the existing matrix marks gaps (e.g. full IDOR matrices, quota lifecycle edges, inbound webhook replay, and the no-password legacy/file/proxy vs `/api/v1` policy inconsistency noted in the matrix).
