# Advanced Networking

## Navigation

- [Documentation index](../README.md)
- [Architecture audit](architecture-audit.md)
- [Stage 1: Network Overview and Remote Access](stage1-network-overview-remote-access.md)
- [Stage 2: Diagnostics and Connection Monitor](stage2-diagnostics-connection-monitor.md)
- [Stage 3: IP Rules and Device Pairing](stage3-ip-rules-device-pairing.md)
- [Stage 4: Network Profiles and Bandwidth Control](stage4-profiles-bandwidth.md)

This section tracks the incremental Advanced Networking module. It is an
in-app feature set only: no admin website, no second HTTP server, and no new
network dependency is introduced.

## Current status

| Area | Status | Notes |
|---|---|---|
| Network Overview | Implemented | Protected `GET /api/v1/network/overview` plus in-app status screen with real listener, address and remote-access state. |
| Remote Access | Implemented (existing subsystem surfaced) | Reuses `RemoteSettingsStore`, `RemoteAccessSettingsActivity` and `RemoteManagementActivity`; no duplicate configuration store or server. |
| Dynamic DNS | Not started | Planned stage. |
| Reverse Proxy | Not started | Planned stage. |
| Tunnel Manager | Not started | Tailscale investigation planned; no VPN engine, permission bypass or background-limit bypass. |
| Network Diagnostics | Implemented | Bounded DNS, ping, port, HTTP and connectivity checks with real timings/errors; admin-only API and in-app runner. |
| Connection Monitor | Implemented | Live PhoneServer-only connection records, measured request bytes and bounded aggregate history. |
| Bandwidth Control | Not started | Planned stage. |
| IP Access Rules | Not started | Planned stage. |
| Device Pairing | Existing remote pairing only | `/api/v1/remote/pairing/*` exists from Phase 7; no new QR/pairing flow added in Stage 1. |
| Network Profiles | Not started | Planned stage. |

The [Stage 1 report](stage1-network-overview-remote-access.md) and
[Stage 2 report](stage2-diagnostics-connection-monitor.md) record the
implemented files, APIs, tests, security decisions and known limitations.

## Order of work

1. Architecture audit + Remote Access — **implemented**
2. Network Diagnostics + Connection Monitor — **implemented**
3. IP Access Rules + Device Pairing — pending
4. Network Profiles + Bandwidth Control — pending
5. Dynamic DNS + Reverse Proxy — pending
6. Tailscale + WireGuard — pending
7. Tests + documentation — incremental; final consolidation pending

Nothing in this section is marked complete until it has code, tests and a
stage report with observed build/test results.
