# Advanced Networking API reference

All routes below are served by the existing `SimpleHttpServer`. The network
routes are dispatched by `DataApi` under `/api/v1`; the two pairing surfaces are
existing routes documented here because the Advanced Networking hub links to
them. There is no second listener, no `/admin` website and no unauthenticated
management endpoint.

## Authorization and limits

- Every `/api/v1/network/*` request first passes `DataApi`'s global per-IP rate
  limit, then bearer/password authentication, and (for API tokens) the
  per-token rate limit, concurrency limit and quota.
- Read routes require an administrator credential or a token with
  `system.read`. An "administrator credential" is either the interactive
  device password or a token whose policy grants admin rights.
- `POST /network/diagnostics` additionally requires admin rights: read-only
  tokens receive `403` even if they hold `system.read`.
- When remote management is enabled with `requireHttps` (the default), the
  network routes also reject non-loopback callers on plain HTTP. Loopback
  callers and LAN-only use with remote management disabled are unchanged.
- These endpoints are read-only except `diagnostics`. DDNS, proxy, profile,
  bandwidth, IP-rule and tunnel settings are edited locally in the app and
  stored in app-private encrypted JSON; they are not exposed as unauthenticated
  or write-only HTTP configuration surfaces.
- The existing pairing endpoints (`POST /api/pair` and `/api/v1/remote/pairing/*`)
  are the public exceptions: they are rate limited, use hashed short-lived
  one-time codes, and issue credentials only after code redemption or admin
  approval. Their QR payloads contain the code, base URL and (for `/api/pair`)
  the TLS fingerprint, never a token, password, API token or private key.

## Network routes

| Method | Path | Authorization | Purpose |
|---|---|---|---|
| `GET` | `/api/v1/network/overview` | admin or `system.read` | Live HTTP/HTTPS listener state, local/private/configured public addresses, certificate fingerprint and remote-access switches. The public address is only the configured HTTPS `publicUrl`; no public-IP discovery or NAT check is performed. |
| `GET` | `/api/v1/network/connections` | admin or `system.read` | PhoneServer-only active handler count, bounded recent connection records and aggregate request/byte counters. Appends a bounded aggregate snapshot to history. |
| `GET` | `/api/v1/network/history?limit=N` | admin or `system.read` | Up to `N` recent aggregate snapshots (`1..120`, default `60`) from the encrypted bounded JSON history. |
| `GET` | `/api/v1/network/ddns` | admin or `system.read` | Masked DDNS provider status, last public IP, last update/error and timestamps. Credentials are never returned. |
| `GET` | `/api/v1/network/proxy` | admin or `system.read` | Reverse-proxy enabled flag and configured host-based rules (upstream host/port are private/loopback literals only). |
| `POST` | `/api/v1/network/diagnostics` | admin | Runs one bounded check or the standard check set. |

### Diagnostics request

```json
{
  "type": "all",
  "target": "127.0.0.1",
  "port": "8080",
  "httpUrl": "http://127.0.0.1:8080/status"
}
```

- `type` is `all`, `dns`, `ping`, `port`, `http` or `connectivity`.
- `target` is a hostname for `dns` and an IP literal for `ping`/`port`.
- `httpUrl` is used by `http` checks (`all` and single-check forms); it must be
  an origin or path with no credentials, query or fragment.
- `port` is bounded to `1..65535`.
- DNS only resolves a name; it is never used as a connection target. Ping,
  port and HTTP checks accept loopback/private IP literals only and reject
  public and link-local addresses before opening a socket. Redirects are not
  followed, TLS validation is not bypassed, and at most 8 KiB of a response is
  read. Each check has a hard timeout and reports real status, detail/error and
  elapsed milliseconds.

## Pairing routes used by Device Pairing

Two existing pairing mechanisms are kept distinct. Both use short-lived hashed
one-time codes; neither QR payload contains a token, password, API token or
private key.

### Remote-management device approval (`DevicePairingActivity`)

These routes require remote management to be enabled; non-loopback calls must
use HTTPS when `RemoteSettings.requireHttps` is on.

| Method | Path | Authorization | Purpose |
|---|---|---|---|
| `GET` | `/api/v1/remote/pairing` | remote `remote.pairing.approve` permission | List pairing requests. |
| `POST` | `/api/v1/remote/pairing` | remote `remote.pairing.approve` permission | Generate a hashed short-lived code and QR payload (`{"code":...,"url":...}`). |
| `POST` | `/api/v1/remote/pairing/request` | public, HTTPS when required | Submit device information using the code. |
| `POST` | `/api/v1/remote/pairing/status` | public, HTTPS when required | Poll with the code; after approval, consume the single-use request and issue the device session. |
| `POST` | `/api/v1/remote/pairing/{id}/approve` | remote `remote.pairing.approve` permission | Register the device and approve the request. |
| `POST` | `/api/v1/remote/pairing/{id}/reject` | remote `remote.pairing.approve` permission | Reject a request. |
| `DELETE` | `/api/v1/remote/pairing/{id}` | remote `remote.pairing.approve` permission | Reject/remove a request. |
| `DELETE` | `/api/v1/remote/devices/{id}` | remote `remote.devices.write` permission | Revoke a device and its sessions. |

Codes expire using `RemoteSettings.pairingTtlMinutes` (default 10) and are
single-use in effect. A device session is issued only after admin approval.

### Add-server QR pairing (`/api/pair`)

| Method | Path | Authorization | Purpose |
|---|---|---|---|
| `POST` | `/api/pair` | valid one-time code; 12 requests/minute per IP | Redeem a hashed QR code and return a scoped editor API token (30-day expiry, 240 requests/minute). |

`PairingPayload.build()` emits
`{"v":2,"type":"phoneserver","url":...,"fingerprint":...,"pairingCode":...,"name":...}`.
The QR carries the one-time code, base URL and TLS fingerprint only; the issued
token is returned once over the pairing response and cannot be recovered from the QR.
