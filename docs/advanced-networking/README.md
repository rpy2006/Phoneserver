# Advanced Networking

## Navigation

- [Documentation index](../README.md)
- [Architecture audit](architecture-audit.md)
- [Stage 1: Network Overview and Remote Access](stage1-network-overview-remote-access.md)
- [Stage 2: Diagnostics and Connection Monitor](stage2-diagnostics-connection-monitor.md)
- [Stage 3: IP Rules and Device Pairing](stage3-ip-rules-device-pairing.md)
- [Stage 4: Network Profiles and Bandwidth Control](stage4-profiles-bandwidth.md)
- [Stage 5: Dynamic DNS and Reverse Proxy](stage5-ddns-reverse-proxy.md)
- [Stage 6: Tunnel Manager (Tailscale and WireGuard)](stage6-tailscale-wireguard.md)
- [Stage 7: Final status, API contract and tests](stage7-final-status.md)
- [Tailscale Remote Access](tailscale-links.md)
- [ngrok Public Access](ngrok-tunnel.md)
- [API reference](api-reference.md)

This section tracks the incremental Advanced Networking module. It is an
in-app feature set only: no admin website, no second HTTP server, and no new
network dependency is introduced.

## Current status

| Area | Status | Notes |
|---|---|---|
| Network Overview | Implemented | Protected `GET /api/v1/network/overview` plus in-app status screen with real listener, address and remote-access state. |
| Remote Access | Implemented (existing subsystem surfaced) | Reuses `RemoteSettingsStore`, `RemoteAccessSettingsActivity` and `RemoteManagementActivity`; no duplicate configuration store or server. |
| Dynamic DNS | Implemented | DuckDNS/No-IP/custom HTTPS providers, Keystore-encrypted credentials, public-IP change detection, real status/errors and scheduled/manual updates. |
| Reverse Proxy | Implemented | Host-based, fixed loopback/private upstreams, HTTPS validation, no open proxy/SSRF, bounded forwarding and optional access-password gate. |
| Tunnel Manager | Implemented (external clients only) | Tailscale/WireGuard client detection, local address state, MagicDNS lookup, verified Tailscale link building and encrypted WireGuard config hand-off. No VPN engine, permission bypass or background-limit bypass. |
| ngrok Public Access | Implemented (optional) | Bundled SHA-256-pinned official arm64 agent, Keystore-encrypted authtoken, single loopback-forwarded HTTPS tunnel, public-host admin block, auto-reconnect, and Create Public Link for websites and file shares. |
| Network Diagnostics | Implemented | Bounded DNS, ping, port, HTTP and connectivity checks with real timings/errors; admin-only API and in-app runner. |
| Connection Monitor | Implemented | Live PhoneServer-only connection records, measured request bytes and bounded aggregate history. |
| Bandwidth Control | Implemented | Process-local PhoneServer-only throttling with measured rates; not system-wide. |
| IP Access Rules | Implemented | Allow/block exact IPs and IPv4 CIDRs, temporary/permanent, enforced before protected routes. |
| Device Pairing | Implemented (existing remote pairing) | `/api/v1/remote/pairing/*` hashed short-lived codes, approval/consume flow; QR contains no reusable secret. |
| Network Profiles | Implemented | Encrypted snapshots with validation and rollback on failed apply. |

Detailed reports: [Stage 1](stage1-network-overview-remote-access.md),
[Stage 2](stage2-diagnostics-connection-monitor.md),
[Stage 3](stage3-ip-rules-device-pairing.md),
[Stage 4](stage4-profiles-bandwidth.md),
[Stage 5](stage5-ddns-reverse-proxy.md),
[Stage 6](stage6-tailscale-wireguard.md).

## Order of work

1. Architecture audit + Remote Access — **implemented**
2. Network Diagnostics + Connection Monitor — **implemented**
3. IP Access Rules + Device Pairing — **implemented**
4. Network Profiles + Bandwidth Control — **implemented**
5. Dynamic DNS + Reverse Proxy — **implemented**
6. Tailscale + WireGuard — **implemented (detection and config hand-off only)**
7. Tests + documentation — implemented; see the [final status report](stage7-final-status.md) for observed build/test results and remaining limits.

All seven stages have code, tests where practical and a stage report. Manual
on-device verification and the pre-existing repository lint baseline remain open;
see the final status report for the exact list.
