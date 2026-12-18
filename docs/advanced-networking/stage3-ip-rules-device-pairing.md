# Stage 3 - IP Rules and Device Pairing

## Scope

This stage hardens existing IP blocking and remote device pairing. It does not add a new HTTP server, SQL database, Compose UI, or `/admin` routes.

## IP rules

**Storage:** `IpBlockStore` (`files/security/blocked-ips.json`, encrypted atomic JSON, app-private). Existing blocked-IP entries remain readable (`ip` field accepted).

**Rule model (`IpBlockStore.Block`):**
- `value`: IP address or IPv4 CIDR (normalized).
- `action`: `block` or `allow`.
- `reason`, `createdAt`, `expiresAt` (0 = permanent), `blockedBy`.
- Legacy `ip` JSON field is still written for compatibility.

**Evaluation (`isBlocked`):** runs in `SimpleHttpServer` before routing. Loopback is never blocked. Rules are evaluated in stored order after pruning expired rules; an `allow` match wins over a `block` match; a `block` match denies with HTTP 403 and the existing blocked-request log/intrusion path.

**Validation / lockout protection:**
- Accepts valid IPv4/IPv6 literals and IPv4 CIDR (`x.x.x.x/0-32`).
- Rejects invalid values, malformed CIDRs, and loopback/loopback-containing CIDR targets.
- Manual temporary rules support 15 minutes and 24 hours; permanent rules are supported for block and allow.

**UI:** `BlockedIpsActivity` / `BlockedIpAdapter` (`Security Center` and Advanced Networking hub) lists rules, shows action/value/expiry/creator, adds rules, and removes rules.

## Device pairing

**Existing secure base kept:** remote pairing uses `RemotePairingStore` with hashed pairing codes (`TokenUtil.hash`), short expiry (`RemoteSettings.pairingTtlMinutes`, default 10), pending/approved/rejected/consumed status, and device session issuance only after approval (`RemoteApi.requestPairing` / `pairingStatus` / approval flow).

**Two existing pairing surfaces are kept distinct:**
- **Remote-management device pairing** (`RemotePairingStore`, `DevicePairingActivity`): admin-generated hashed short-lived code, admin approval, then a device session. The QR payload is `{"code":...,"url":...}` with an HTTPS base URL (`HttpsConfig.qrBaseUrl()`); it contains no session token, password, API token or private key. Codes are not logged; consumed/rejected requests are not active; status consume marks the request consumed and issues the session once. The screen refuses to generate a code unless HTTPS and pairing are enabled.
- **Add-server / QR pairing** (`PairingStore`, `PairingApi`, `QrFragment`, `QrCodeActivity`): one-time hashed code that is redeemed through `POST /api/pair` for a scoped editor API token (30-day expiry, 240 requests/minute). `PairingPayload.build()` emits `{"v":2,"type":"phoneserver","url":...,"fingerprint":...,"pairingCode":...,"name":...}`. The QR contains the one-time code, base URL and TLS fingerprint only; it never contains the issued token, a password or a private key. `PairingStore` hashes codes, expires them and allows a bounded number of attempts.

Device identity for remote-management pairing is stored as a `RemoteDevice` record; sessions are revocable from Registered Devices (`RemoteDeviceStore.revoke` + session revoke). Revoked devices cannot continue using revoked sessions.

**APIs/UI:** `POST /api/pair` (Add-server QR pairing) and `/api/v1/remote/pairing/*` (remote-management approval flow, documented in `api/remote-api.md`). `DevicePairingActivity` and `RegisteredDevicesActivity` are the existing UI. Advanced Networking hub links to Device Pairing and IP Rules.

## Files changed

- `app/src/main/java/com/yadaventerprise/phoneserver/data/security/IpBlockStore.java` - IP/CIDR allow/block rules, expiry, matching, compatibility.
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/security/BlockedIpsActivity.java` - rule creation/removal UI.
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/security/BlockedIpAdapter.java` - rule display.
- `app/src/main/java/com/yadaventerprise/phoneserver/ui/network/AdvancedNetworkingActivity.java` - hub links.
- `app/src/main/res/layout/activity_advanced_networking.xml` - hub rows.
- `app/src/test/java/com/yadaventerprise/phoneserver/data/security/IpBlockStoreTest.java` - rule tests.
- `docs/advanced-networking/stage3-ip-rules-device-pairing.md` - this report.

## Verification

- `:app:testDebugUnitTest --tests com.yadaventerprise.phoneserver.data.security.IpBlockStoreTest` passed.
- Full gate to be recorded in the final stage report for this run.

## Limitations

- CIDR matching is implemented for IPv4 CIDR rules; IPv6 rules support exact address matching, not IPv6 prefix CIDR matching.
- Allow rules are intended for trusted LAN/admin recovery cases; they override block rules, so operators should use narrow values.
- Pairing still depends on the existing remote-management model (HTTPS required for pairing QR base URL, admin approval flow). It does not add internet discovery/NAT traversal.
- No push/in-app notification exists for new pairing requests; the admin reviews pending requests in the pairing screen.
