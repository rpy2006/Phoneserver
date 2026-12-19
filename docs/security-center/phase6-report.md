# Phase 6 implementation report — webhook secret persistence

Date: 2026-12-19
Status: implemented, built and tested.

## Scope

The webhook store previously serialized configs with `toJson()`, which omits
the HMAC secret. Any save (including a delivery status update) wrote the secret
out of the file, so signatures silently broke after a restart. Secrets are now
persisted only as Keystore ciphertext and are restored on load.

## Delivered code

| File | Change |
|---|---|
| `data/webhooks/WebhookConfig.java` | New `secretEncrypted` field. `toJson(boolean includeSecret)` writes only ciphertext (`secretEncrypted`); the plaintext `secret` is never serialized. `fromJson` reads ciphertext and keeps legacy plaintext only in memory for migration. `hasSecret()` covers both forms. |
| `data/webhooks/WebhookStore.java` | Injectable `SecretBox`; production uses Android Keystore, host tests use the shared `HostSecretBox`. Load decrypts the secret into memory (unreadable ciphertext fails closed to an empty secret). Save re-encrypts it and persists ciphertext only. Delivery status updates no longer erase the secret. |
| `data/security/HostSecretBox.java` | Shared host-test AES/GCM box; `ContentStore` now uses it too. |
| `ui/security/WebhookEditActivity.java` | The HMAC secret is write-only in the UI: blank means keep the existing secret. |
| `network/http/SystemApi.java` | `hasSecret` reporting uses `WebhookConfig.hasSecret()` so restored ciphertext still reports a configured secret. |

## Security properties

- No plaintext HMAC secret is written to JSON, even in the encrypted store file.
- Restarting the app preserves signing capability.
- Legacy plaintext secrets are migrated on the next save.
- A secret that cannot be decrypted is dropped rather than used with an
  unknown key (fail closed).
- UI and API responses never echo the secret back.

## Tests

New: `WebhookStoreSecretPersistenceTest` (save/reload, delivery status update,
legacy migration, unreadable ciphertext). Extended `WebhookConfigTest`.

Verification: `testDebugUnitTest` + `assembleDebug` — **562 tests, 205
host-skipped, 0 failures, 0 errors**; debug APK assembled.
