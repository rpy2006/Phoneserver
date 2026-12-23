# Password Vault (Phase 3)

Passphrase-protected credential vault with Keystore-wrapped keys and on-demand secret reveal.

## Reused foundations
- `SecuritySecretStore.BOX` / `ModuleSecretBox` (Android Keystore AES-GCM) wraps the random vault DEK.
- `JsonStorage.writeJsonAtomic(..., true)` + `SecurityPaths.restrict` for encrypted vault config/entries/audit.
- `SharePassword` PBKDF2-SHA256 (120000 iterations, salted, constant-time verify) for passphrase verification.
- `BiometricReauth` for local UI unlock/reveal confirmation (biometric when available, password fallback).
- `DataApi` auth + `ZeroTrustPipeline` + `TokenPolicy.SYSTEM_READ/WRITE`; admin required for audit clear.

## Behaviour
- Vault must be initialized with a 12-256 char passphrase. A random 256-bit DEK is generated and stored only Keystore-wrapped.
- Entry secrets/notes are encrypted with AES-256-GCM under the DEK (`v1:` payload). Stored JSON and public API metadata never include plaintext secrets or the DEK/passphrase hash.
- Reveal requires passphrase verification and is rate-limited; responses use `Cache-Control: no-store`.
- Audit log stores only redacted action/id/time/success (no secrets, no passphrases).
- URL policy accepts only `https://`/`http://` targets.
- Password generator uses `SecureRandom`.

## HTTP API (`/api/v1/modules`)
| Method | Path | Permission | Description |
|---|---|---|---|
| GET/PATCH | `/vault` | `system.read`/`system.write` | Config + metadata entries / update policy. |
| POST | `/vault/init` | `system.write` | Initialize vault passphrase + DEK. |
| POST | `/vault/unlock` | `system.read` | Verify passphrase (no secret material returned). |
| PATCH | `/vault/passphrase` | `system.write` | Rotate passphrase verifier. |
| GET/POST | `/vault/entries` | `system.read`/`system.write` | List metadata / create entry. |
| GET/PATCH/DELETE | `/vault/entries/{id}` | `system.read`/`system.write` | Metadata/read/update/delete. |
| POST | `/vault/entries/{id}/reveal` | `system.read` | Reveal secret/notes (passphrase required, no-store). |
| POST | `/vault/generate` | `system.read` | Generate strong password (no-store). |
| GET/DELETE | `/vault/audit` | `system.read` / admin | Redacted audit / clear audit. |

## UI
Navigation drawer -> **Modules** -> **Password Vault**: initialize/unlock, create entry, generate password, biometric+passphrase reveal, metadata list, redacted audit.

## Tests
`VaultModuleTest` (Robolectric): initialize/create/reveal with no secret exposure, wrong-passphrase rejection+audit, generator/URL policy.
