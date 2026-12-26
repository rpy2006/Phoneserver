# ngrok Public Access

## Purpose

ngrok Public Access gives hosted websites and token-protected file shares a public HTTPS URL that can be opened from another device without port forwarding, a public IP, or TLS certificates on the phone. Local LAN access continues to work exactly as before and stays available when the tunnel is off.

The official ngrok v3 arm64 agent is bundled in the APK at `app/src/main/jniLibs/arm64-v8a/libngrok_agent.so` with a pinned SHA-256 digest (`NgrokTunnelManager.BINARY_SHA256`) and `android:extractNativeLibs="true"`. `NgrokTunnelManager.resolveBinary` verifies the digest and grants owner-execute permission on the extracted library (or an owner-private verified copy if needed) before launching it. There is no silent runtime download or unverified binary execution.

## Architecture

- **One HTTP listener:** the agent forwards a single named endpoint (`phoneserver`) to `http://127.0.0.1:8080`, the existing `ServerService` listener. No second web server is started.
- **One tunnel for all public routes:** the same public HTTPS base serves hosted website routes (`/sites/<slug>/`), file share routes (`/s/<token>`), and other existing PhoneServer HTTP routes.
- **Loopback control API:** `127.0.0.1:4040` (`web_addr`), never bound to a LAN or public interface. `/api/status`, `/api/endpoints` and `/api/tunnels` are inspected locally to discover the assigned URL and to verify agent readiness.
- **No credentials in artifacts:** the ngrok authtoken is encrypted with Android Keystore (`NgrokSecretStore`, `ngk1:` ciphertext) in `NgrokConfigStore` (`remote/ngrok-tunnel.json`). Plaintext is passed only via the child process environment (`NGROK_AUTHTOKEN`), never argv, config YAML, logs, notifications, audit entries, or API responses. `SSL_CERT_DIR=/system/etc/security/cacerts` is set so the Go agent trusts Android system CAs.
- **Supervision:** `NgrokTunnelManager` runs on a dedicated background thread owned by `ServerService`. It handles confirmation checks, SHA-256 verification, endpoint readiness probing, bounded backoff auto-reconnect, server stop/restart, network changes, and duplicate-process prevention. On service destruction the child process and connectivity receiver are cleaned up.

## Configuration

Generated at `files/ngrok/agent.yml` from `NgrokTunnelManager.writeAgentConfig`:

```yaml
version: 3
agent:
  web_addr: 127.0.0.1:4040
  update_check: false
  remote_management: false
  inspect_db_size: 1048576
endpoints:
  - name: phoneserver
    upstream:
      url: http://127.0.0.1:8080
    traffic_policy:
      on_http_request:
        - expressions:
            - req.url.path.startsWith('/admin')
          actions:
            - type: custom-response
              config:
                status_code: 403
                body: PhoneServer admin is not publicly exposed
        - expressions:
            - req.url.path.startsWith('/api/v1/admin')
          actions:
            - type: custom-response
              config:
                status_code: 403
                body: PhoneServer admin API is not publicly exposed
```

The agent is launched as `ngrok start --config <agent.yml> phoneserver`, which uses the named endpoint (and its traffic policy) without creating duplicate endpoints.

## Security model

- Explicit confirmation is required before exposing PhoneServer publicly, and every start/stop/config/token change is written to `RemoteAuditStore`.
- `NgrokHostGuard` blocks `/admin` and `/api/v1/admin/*` when a request arrives with an ngrok `Host`, `X-Forwarded-Host`, `Via`, or `Forwarded` header, independently of the traffic policy.
- Website visibility, asset path guards, share tokens, expiry, password protection, max-download counts, and permissions remain enforced by the existing HTTP handlers; the tunnel does not bypass authorization or expose unrestricted filesystem paths.
- Revoking or rotating a share (`ShareEditActivity`) invalidates its public link immediately because the public URL still resolves through `/s/<token>`.
- The ngrok authtoken can be replaced or removed at any time; removing it also stops the active tunnel.
- Admin-only management: `/api/v1/admin/ngrok/*` requires an authenticated admin session and CSRF token for unsafe methods.

## UI and API

- **Navigation drawer > Network & ngrok** (also **Settings > ngrok Public Access** and **Advanced Networking > Tunnel Manager > ngrok Public Access**) opens `NgrokActivity` directly: status (Connected / Connecting / Disconnected / Error), public URL, local upstream, direct LAN URL, connection duration, last attempt, last error, encrypted-token state, auto-reconnect, token save/remove, create/stop/reconnect/test, copy/open URL, Create Public Link, and local network access summary.
- **Website Hosting** and **Share Edit**: a "Create Public Link" button starts/confirms the tunnel if needed, builds the public HTTPS URL for the selected site or `/s/<token>` share, and copies it. Existing local links remain visible alongside the public link.
- **Admin Panel 2.0 > Network**: ngrok status block, public link routes table, last created public link, public exposure warning, and admin-only controls (`/api/v1/admin/ngrok/{status,configure-token,remove-token,confirm-exposure,set-auto-reconnect,start,stop,reconnect,test,public-link}`).

## Local network access

The phone's detected IPv4 addresses and port (`ServerService.PORT`, default 8080) are shown in the ngrok screen and in Network Overview. Devices on the same Wi-Fi/LAN can still use `http://<local-ip>:8080` with no tunnel, no HTTPS setup, and no ngrok account. The public HTTPS URL is only needed for devices on other networks.

## Verification

`NgrokTunnelTest` (plain JVM) verifies token validation, redaction of token/IP/credential patterns, remote HTTPS URL validation, public-host admin guards, generated agent YAML (loopback upstream, disabled update/remote management, admin traffic policy), and the pinned SHA-256 of the bundled agent. `ngrok config check --config <agent.yml>` validates the generated configuration against the official binary.

Live end-to-end tunnel establishment requires a valid ngrok authtoken and outbound TCP/443 access to ngrok (`connect.ngrok-agent.com`). When egress is blocked (for example, `ERR_NGROK_8002` / `ERR_NGROK_8008`), the manager reports a redacted error and leaves local access operational.
