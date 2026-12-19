# Phase 4 implementation report — credentials and legacy transports

Date: 2026-12-19
Status: implemented, built and tested.

## Scope

- Keystore-backed storage for the shared access password, with one-time
  migration of legacy plaintext values.
- Bind HTTP Basic credentials to the configured username.
- Disable the `?pw=` query-string credential transport by default.
- Close the resumable-upload route gap where a configured password could be
  bypassed by `/api/upload/session|status|chunk|complete|abort`.

## Delivered code

| File | Change |
|---|---|
| `data/storage/ContentStore.java` | `access_password_encrypted` stores versioned Keystore ciphertext via the existing `SecretBox` seam; legacy `access_password` is migrated on first read and never rewritten. An unreadable ciphertext resolves to an unguessable sentinel so authentication fails closed. New `allow_query_password` setting defaults to false. A process-local box is used only under Robolectric (`Build.FINGERPRINT == robolectric`); real devices always use Android Keystore. |
| `network/http/CredentialVerifier.java` | New single verifier for header/password, Basic, optional query password and username binding. No credential is logged or persisted. |
| `network/http/DataApi.java` | Interactive password auth delegates to `CredentialVerifier`; query credentials are rejected unless explicitly enabled. |
| `network/http/SimpleHttpServer.java` | Legacy file routes delegate to `CredentialVerifier`; resumable upload routes are now inside the same remote-access and password gate. |

## Security properties

- Plaintext access passwords are no longer written to SharedPreferences.
- A missing or corrupt Keystore cannot turn a protected server into an open one.
- Basic auth with a different username is rejected when a username is configured.
- Query-string credentials no longer leak by default; opt-in preserves
  compatibility with old clients.
- Resumable uploads cannot bypass the configured password.

## Tests

New: `ContentStorePasswordTest`, `CredentialVerifierTest`,
`CredentialHardeningApiTest` (migration, ciphertext-only storage, fail-closed
decryption, username binding, query transport default/opt-in, upload route gap).

Verification: `compileDebugJavaWithJavac` and `testDebugUnitTest` pass —
**551 tests, 205 host-skipped, 0 failures, 0 errors**. `assembleDebug` remains
green from the previous baseline and is re-run at the final gate.

## Remaining work

Trusted-device ASC workflow, persistent abuse controls, file-access audit
tuples, notifications, zero-trust pipeline (including webhook secret
persistence), remaining ASC sections, and final full gate.
