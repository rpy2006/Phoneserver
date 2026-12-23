# QR Manager

Phase 4 module for generating and managing QR codes locally.

## What it does
- Generates QR PNGs from text/URLs using the existing ZXing QR generator pattern already used by sharing/pairing screens.
- Saves a local QR catalog (name + payload + size/margin metadata) in app-private module storage.
- Saved QR payloads are encrypted at rest with `ModuleSecretBox` (Android Keystore-backed AES-GCM in production; host-safe test seam only in tests).
- UI supports preview, save, select/cycle, and delete.

## API
All endpoints require an authenticated session or token and are served through `ZeroTrustPipeline`.

- `GET /api/v1/modules/qr` — config + saved items (`system.read`)
- `PATCH /api/v1/modules/qr` — update config (`system.write`)
- `POST /api/v1/modules/qr/render` — render QR PNG from JSON body `{content,size,margin}` (`system.read`, no-store)
- `GET /api/v1/modules/qr/items` — list saved items (`system.read`, no-store)
- `POST /api/v1/modules/qr/items` — create saved item (`system.write`)
- `GET /api/v1/modules/qr/items/{id}` — get saved item (`system.read`, no-store)
- `PATCH /api/v1/modules/qr/items/{id}` — update saved item (`system.write`)
- `DELETE /api/v1/modules/qr/items/{id}` — delete saved item (admin)
- `GET /api/v1/modules/qr/items/{id}/image` — render saved QR PNG (`system.read`, no-store)

## Security
- No `/admin` routes; module API is only under `/api/v1/modules/qr/*`.
- Sensitive responses use `Cache-Control: no-store`.
- QR payloads are not logged; errors are redacted.
- Saved payloads are encrypted at rest; IDs are strictly validated.
- Render/input sizes are bounded (`QrPolicy`).

## Storage
- `files/modules/qr-config.json`
- `files/modules/qr-items.json` (encrypted payload field)

## Tests
- `QrPolicyTest`
- `QrStoreTest`
