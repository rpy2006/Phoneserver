# Remote Restart

Remote Restart lets an authenticated administrator restart the PhoneServer service without touching the Android device.

## What it does

- Stops accepting new requests, then stops the HTTP/HTTPS server gracefully so active requests can finish within a short grace window.
- Restarts the server through the existing `ServerService` foreground-service lifecycle (`ACTION_RESTART`).
- Verifies health after restart before marking the restart as completed.
- Stores restart state/progress in encrypted app-private JSON (`files/system/restart-state.json`).
- Records restart requests/results in system events and the remote audit log.

## Controls

- **Local dashboard:** System Management shows restart status, last restart time/result, and a Restart button with confirmation.
- **System API (admin, authenticated):** `POST /api/system/restart` with `{"confirm":true}`.
- **Remote API (admin role + `server.control`, authenticated):** `POST /api/remote/server/restart` with `{"confirm":true}`.

## Safety

- Requires authenticated admin/owner credentials; non-admin remote users are rejected and audited.
- Remote restart requires HTTPS unless the request is loopback.
- Duplicate restart requests are rejected while a restart is in progress; a short cooldown prevents rapid repeat restarts.
- Restart uses existing server lifecycle; it does not reboot Android, does not call force-stop, and does not kill unrelated processes.
- Server Watchdog state is updated after restart verification so watchdog/recovery logic sees the new health state.

## Limitations

- This restarts only the PhoneServer service/listeners, not the whole Android app process or device.
- Active long-running requests may be interrupted at the socket close boundary after the graceful wait.
- If HTTPS is not configured/reachable, remote restart from another device is blocked by design; use local dashboard or a trusted loopback/admin channel.
