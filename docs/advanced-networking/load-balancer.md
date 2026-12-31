# Load Balancer and Multi-Node Traffic Distribution

PhoneServer can act as an in-process layer-7 reverse-proxy gateway that
distributes real client requests across other registered PhoneServer instances
on a private LAN or Tailscale tailnet. It reuses the single existing
`SimpleHttpServer` listener (HTTP 8080, optional HTTPS 8443) — it does **not**
start a second HTTP server, does not introduce a new dependency, and does not
simulate nodes or traffic.

## What it does and does not do

| Capability | Behavior |
|---|---|
| Traffic distribution | Real HTTP requests matching an explicitly allowed `Host` header are forwarded to healthy registered nodes using round-robin, least-connections, weighted, or load-aware policy. |
| Failover | Health probes run on a configurable interval. Nodes failing `failureThreshold` consecutive probes leave rotation; safe idempotent requests can fail over to another node. |
| Traffic shaping | **Not implemented.** Bandwidth limits (`BandwidthLimiter`) remain process-local to each device; the gateway does not shape or reserve upstream bandwidth. |
| Shared storage / sessions | **Not implemented.** Files are not replicated across nodes, and login sessions/cookies issued by one node are not recognized by another. Uploads sent to node A will not appear on node B. |
| Authentication / permissions | Preserved end-to-end. Client `Authorization`, cookies and file-sharing permissions are forwarded unchanged; every node enforces its own access rules. The gateway never bypasses node permissions. |

## Setup

1. On each remote PhoneServer device, open **Advanced networking → Load Balancer**
   (or **Dashboard → Load Balancer → Manage nodes**), enable **Accept authenticated
   gateway probes**, and configure a shared node secret (16+ characters, generated
   or pasted from the gateway). Only the SHA-256 hash of this secret is stored on
   the node role.
2. On the gateway device, open **Load Balancer → Add remote PhoneServer node** and
   enter the node's name, private LAN IPv4 or Tailscale MagicDNS (`*.ts.net`)
   hostname, port (8080 HTTP or 8443 HTTPS), TLS/fingerprint if used, weight
   (1-10), and the same shared secret. The gateway stores the secret as Android
   Keystore ciphertext (`ks1:`) inside an encrypted `JsonStorage` sidecar.
3. Add the gateway's LAN/Tailscale host to **Allowed Host headers** (the
   **Allow this LAN address** button fills in the active LAN IPv4). Without an
   allowed host, **no client traffic is proxied**.
4. Choose a routing policy, health interval (2-300 s), failure threshold (1-10),
   connect/read timeouts (0.5-60 s), safe retries (0-2), and max active
   connections (1-128), then **Save routing settings** and **Start gateway**.

The gateway only forwards to LAN private IPv4 (`10/8`, `172.16/12`, `192.168/16`),
Tailscale CGNAT IPv4 (`100.64/10`) or verified `*.ts.net` MagicDNS hostnames
that resolve exclusively to private/CGNAT IPv4. Loopback, link-local, multicast,
public IPs, arbitrary hostnames and this device's own listeners are rejected.

## Routing policies

- **Round robin**: rotates across eligible healthy nodes.
- **Least connections**: prefers the lowest sum of reported and in-flight
  connections, breaking ties by fewer proxied requests.
- **Weighted**: distributes proportionally to node weight (1-10).
- **Load aware**: scores measured CPU (40%), RAM (30%), connection load (20%)
  and response time (10%), divided by node weight; avoids nodes at >=90% CPU,
  >=95% RAM, or >=85% of `maxActiveConnections` while less-loaded candidates exist.

Node metrics come from authenticated probes of `GET /api/v1/cluster/node/health`,
which returns real `ResourceMonitor`, `ConnectionMonitor` and `ServerStats`
readings plus uptime, port and server state. Dashboard and the Load Balancer
screen show per-node requests, CPU, RAM, active connections, response time,
bytes in/out, health status, distribution chart and recent failure alerts.

## Failure handling and traffic safety

- Unhealthy or disabled nodes are excluded from selection. When every node is
  unavailable, the gateway returns `502`/`503`/`504`, never a fake response.
- Retries are limited to `maxRetries` and only for GET/HEAD/OPTIONS (and PUT/DELETE
  with an explicit `Idempotency-Key`). Non-idempotent POST/PATCH and streamed
  request bodies are never replayed.
- Request headers (including `Authorization`, cookies and content type) are
  preserved; hop-by-hop headers are replaced with `Connection: close`, and
  `X-Forwarded-For`, `X-Forwarded-Host` and `X-Forwarded-Proto` are added.
- Upload and download bodies stream in 8 KiB chunks with no 1 MiB memory cap.
- WebSocket upgrades (`Upgrade: websocket` + `Connection: Upgrade`) are relayed
  as a full-duplex raw socket tunnel with a 60 s idle timeout.
- Redirects are never followed. Host header gating plus management-path
  exclusions prevent the gateway from becoming an open proxy.

## Private management API

All gateway management lives under `/api/v1/cluster/gateway/*`, requires an
existing administrator credential (admin session + CSRF, remote session, or
authorized bearer token), uses existing rate limits and is **never proxied**:

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/v1/cluster/gateway/status` | Real gateway state, config, node health, stats and alerts |
| GET | `/api/v1/cluster/gateway/stats` | Same measured snapshot |
| POST | `/api/v1/cluster/gateway/secret` | Generate a new one-time node secret |
| POST/PUT | `/api/v1/cluster/gateway/config` | Update policy, allowed hosts, intervals, timeouts and limits |
| POST/PUT | `/api/v1/cluster/gateway/node` | Save/enable/disable/remove/reconnect/rotate secret for a node |
| POST/PUT | `/api/v1/cluster/gateway/local` | Enable local node role and set its secret hash |

Node telemetry (`GET /api/v1/cluster/node/health`) is protected by the
`X-PhoneServer-Cluster-Key` header (constant-time SHA-256 verification) plus
the local node switch and per-IP probe rate limiting. No management endpoint is
reachable anonymously or through the public traffic path.

## Tests, verification and limitations

Pure-JVM tests cover config/clamping, safe retries, SSRF/self-forwarding
validation, encrypted persistence, all four selection policies, allowed-host
gating, and real loopback socket tests for header-preserving streaming uploads
and bidirectional WebSocket upgrades.

Run: `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`.

**Limitations**

- Cross-device behavior (actual multi-phone distribution, failover, TLS pinning
  and file transfers) requires multiple installed PhoneServer devices; it cannot
  be fully exercised in a single-device or host-JVM environment.
- Node role secrets and gateway node secrets are paired manually; there is no
  automatic peer discovery, quorum, or distributed consensus.
- Node health reports are point-in-time snapshots; the gateway has no global
  view of another node's active client uploads unless that node reports them.
- `SimpleHttpServer` remains one request per client connection with
  `Connection: close`; WebSocket upgrade is the only long-lived tunnel.
- Counters are process-local and reset on app restart (like `ServerStats`).
