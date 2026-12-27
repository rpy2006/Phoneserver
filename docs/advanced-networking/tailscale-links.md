# Tailscale Remote Access

Tailscale is the recommended way to reach PhoneServer from another device. It creates a private,
encrypted tailnet between devices you authorize; PhoneServer does not run a VPN engine, request
VPN permission, or handle Tailscale keys or peer lists.

## How it works

- Install and sign in to the official **Tailscale** Android app (`com.tailscale.ipn`) on this phone
  and on the other device with the same tailnet.
- PhoneServer's HTTP listener binds all interfaces on port `8080`, so it is already reachable at
  this phone's Tailscale `100.64.0.0/10` address or MagicDNS hostname:
  `http://<tailscale-address>:8080`.
- PhoneServer detects locally visible `100.x` interface addresses, probes its own
  `/api/v1/health` endpoint on each candidate, and only reports a link as working after the
  listener answers.
- Optionally set a MagicDNS hostname in **Network & Tailscale** to build links such as
  `http://phone.tailnet.ts.net:8080/s/<token>`.

## UI

- **Navigation drawer → Network & Tailscale** (also **Settings → Network & Tailscale** and
  **Advanced Networking → Tunnel Manager → Tailscale (recommended)**) opens `TailscaleActivity`:
  - Tailscale app status, detected local `100.x` address(es), and MagicDNS suffix.
  - Verified server base URL with **Save Host**, **Test Connection**, **Copy Server URL**, **Open**.
  - **Create Tailscale Link** for a website path (`sites/<slug>/`) or file share (`s/<token>`),
    verified before the link is shown or copied.
  - **Open Tailscale** hand-off button and MagicDNS lookup.
- **Website Hosting → Create Public Link** and **Share Edit → Create Public Link (Tailscale)**
  create a verified tailnet link for the selected site or share.

## Admin API

Admin-only endpoints under `/api/v1/admin/tailscale`:

| Method | Endpoint | Purpose |
| --- | --- | --- |
| GET | `/api/v1/admin/tailscale/status` | Client status, detected addresses, configured host, verified base URL, local URL |
| POST | `/api/v1/admin/tailscale/test` | Probe `/api/v1/health` on detected/configured Tailscale hosts |
| POST | `/api/v1/admin/tailscale/set-host` | Validate and store a `100.x.y.z` address or MagicDNS hostname |
| POST | `/api/v1/admin/tailscale/create-link` | Verify reachability and return a non-admin tailnet link |

Admin paths (`/admin`, `/api/v1/admin/*`) are rejected by the link builder. Website visibility and
file share tokens, expiry, passwords and permissions remain enforced by the existing HTTP server.
All link creations and host changes are recorded in the admin audit log.

## Local access and optional ngrok

Local LAN access (`http://<local-ip>:8080`) continues to work with Tailscale off or offline.
The optional ngrok Public Access screen remains available under **Tunnel Manager** for public
internet access without tailnet membership, but requires a valid authtoken and outbound TCP/443
to ngrok.
