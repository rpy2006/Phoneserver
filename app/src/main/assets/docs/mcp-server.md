# PhoneServer MCP Server

## Navigation

- [Documentation index](../README.md)
- [Data API](data-api.md)
- [Architecture](../architecture/overview.md)
- [Security overview](../security/overview.md)
- [Phase 9 authorization matrix](../security/phase9-endpoint-authorization-matrix.md)

PhoneServer implements a **Model Context Protocol (MCP)** server so compatible AI
clients can inspect authorized PhoneServer state. Phase 1 deliberately exposes
only read-only tools by default. Destructive tools are hidden and cannot run
unless an administrator opts in; even then they require an action-specific write
permission, a write-capable credential, and a one-use confirmation challenge.

This is a Streamable-HTTP transport implementation of MCP protocol revision
`2025-06-18`, with fallback negotiation for `2025-03-26`. It reuses the existing
`/api/v1` authentication, token policy, project scope, rate limits and quota
accounting. It does **not** add a second HTTP server or a second auth stack.

---

## 1. Endpoint and lifecycle

| Property | Value |
|---|---|
| Endpoint | `POST /api/v1/mcp` |
| Other methods | `405`, with `Allow: POST` |
| Content type | `application/json; charset=utf-8` |
| Response headers | `MCP-Protocol-Version: 2025-06-18`, `Cache-Control: no-store` |
| Transport | Streamable HTTP, single JSON-object responses; notifications return `202` |
| Streaming | No SSE and no server-to-client requests in phase 1 |
| Endpoint permission | `developer.read` (or administrator password/admin token) |

The endpoint itself is authenticated and authorized by `DataApi`. Each
`tools/call` is then checked again against the permission required by that
specific tool. A caller therefore needs both endpoint access and tool access.

Initialize a session-like exchange (there is no durable server-side session):

```http
POST /api/v1/mcp HTTP/1.1
Authorization: Bearer pst_...
Content-Type: application/json

{
  "jsonrpc": "2.0",
  "id": 1,
  "method": "initialize",
  "params": {
    "protocolVersion": "2025-06-18",
    "capabilities": {},
    "clientInfo": { "name": "example-client", "version": "1.0" }
  }
}
```

The response reports the negotiated protocol version, the `tools` capability
with `listChanged: false`, and server info. Follow with the notification:

```json
{"jsonrpc":"2.0","method":"notifications/initialized"}
```

`ping` is supported for both requests and notifications. Requests use standard
JSON-RPC 2.0 errors: `-32700` parse error, `-32600` invalid request, `-32601`
method not found, `-32602` invalid params, and `-32603` internal error.

---

## 2. Read-only tools

Seven tools are advertised by default. Every result contains a text `content`
block and a `structuredContent` object produced by the server. Descriptions and
JSON Schemas are also available from `tools/list`.

| Tool | Required permission | Arguments | What it returns |
|---|---|---|---|
| `get_server_status` | `system.read` | `detail` (optional boolean) | Recorded status, health score, request outcomes, warnings; `detail=true` adds the full diagnostics snapshot |
| `get_storage_usage` | `system.read` | none | Device volume totals/free space and PhoneServer content counts |
| `list_files` | `files.read` | `projectId`, `folder`, `limit` (1–500) | Indexed file metadata only; no file contents |
| `search_files` | `files.read` | `query` (required), `projectId`, `limit` (1–500) | Case-insensitive filename matches; no file contents |
| `get_api_usage` | `analytics.read` | `sinceHours` (1–720), `limit` (0–100) | Bounded usage summary, top endpoints and redacted recent samples |
| `get_backup_status` | `backups.read` | `projectId`, `limit` (0–50) | Backup inventory counts, sizes, validity flags and samples; **does not verify backup contents** |
| `get_security_events` | `system.read` | `limit` (1–200) | Redacted durable auth/block/rate-limit events |

`projectId` is always constrained by the credential's project scope: an
unscoped token may select any existing project, a scoped token may only select
its own project, and omitting `projectId` uses the token's scope (all projects
for an unscoped caller). An out-of-scope request is rejected by the server, not
left to the model to decide.

These tools report **recorded state only**. They do not infer causes, fabricate
device verification, claim that backups were validated, or read file contents.
Manual on-device verification remains `NOT VERIFIED` when no device was
available.

Example:

```json
{
  "jsonrpc": "2.0",
  "id": 2,
  "method": "tools/call",
  "params": {
    "name": "get_server_status",
    "arguments": { "detail": false }
  }
}
```

---

## 3. Separately permissioned destructive tools

Two tools exist in a separate allow-list and are **not advertised** by
`tools/list` unless `exposeDestructiveTools` is enabled by an administrator:

| Tool | Required permission | Extra gate | Effect |
|---|---|---|---|
| `create_backup` | `backups.write` | write-capable credential + one-use confirmation | Creates a project backup with a note identifying the MCP client |
| `clean_temp_files` | `system.write` | write-capable credential + one-use confirmation | Deletes only PhoneServer app view-cache files |

These tools reuse the same backend-owned safety model as the AI action catalog:
the model cannot invent actions, cannot widen permissions, and cannot skip
confirmation. The first call changes nothing. It returns a tool result with
`isError: true` and this `structuredContent`:

```json
{
  "errorCode": "CONFIRMATION_REQUIRED",
  "confirmationRequired": true,
  "challenge": "one-use-uuid",
  "expiresInSeconds": 300,
  "requiredPermission": "backups.write",
  "operationHash": "sha256-of-the-exact-arguments"
}
```

The client must show the operation to the user. The final call repeats the
**same arguments**, adds `confirm: true` and the `challenge`, and is accepted
only when the challenge is unexpired, unused, bound to that caller, bound to
that tool, and bound to the hash of those arguments. A missing, expired,
replayed or altered challenge yields `INVALID_CONFIRMATION` and no state change.

Having `developer.write` alone is not enough: `create_backup` also needs
`backups.write`, and `clean_temp_files` also needs `system.write`, on a
write-capable credential. If destructive tools are disabled, the response is
`TOOL_DISABLED` before any executor runs.

---

## 4. Operator configuration and developer activity

These routes are normal authenticated `/api/v1/developer/*` endpoints. They are
not model-controlled MCP tools.

| Method | Path | Permission | Purpose |
|---|---|---|---|
| `GET` | `/api/v1/developer/mcp` | `developer.read` | MCP status, protocol versions, methods, tool definitions and current settings |
| `PATCH` | `/api/v1/developer/mcp` | `developer.write` + write-capable credential | Update `enabled`, `allowedOrigins`, `exposeDestructiveTools` |
| `GET` | `/api/v1/developer/mcp/health` | `developer.read` | Endpoint enablement, protocol/tool counts and last activity time |
| `GET` | `/api/v1/developer/mcp/activity?limit=100` | `developer.read` | Bounded, redacted JSON-RPC activity log |

`PATCH` example:

```json
{
  "enabled": true,
  "allowedOrigins": "https://developer.example.com",
  "exposeDestructiveTools": false
}
```

Settings are stored in encrypted app-private JSON at
`filesDir/developer/mcp-settings.json`. Defaults are: enabled, no configured
browser origins, destructive tools hidden. Wildcards in `allowedOrigins` are
rejected.

The activity log stores up to 500 entries in encrypted app-private JSON at
`filesDir/developer/mcp-activity.json`. Each entry records time, actor, owner,
JSON-RPC method, tool name, required permission, HTTP status, duration, error
flag and redacted detail. It never stores tool arguments, bearer tokens,
passwords or challenge values. Pending confirmations are stored separately in
`filesDir/developer/mcp-confirmations.json`, expire after five minutes, and are
deleted when consumed.

---

## 5. Origin validation and browser safety

Native MCP clients normally omit the HTTP `Origin` header and are allowed. A
browser client must send an `Origin` that is either:

- a loopback origin (`http://localhost:*`, `http://127.0.0.0/8:*`, or
  `http://[::1]:*`), or
- an exact `http(s)://host[:port]` value from `allowedOrigins`.

Origin strings with a path, query, fragment or userinfo are rejected. The
configuration accepts a comma-separated list of exact origins; `*` is never
accepted. This prevents a hostile web page from using the user's browser to
drive the local MCP endpoint (DNS rebinding).

Clients may also send `MCP-Protocol-Version`; an unsupported value returns
`400`. Custom bearer-token and password authentication is used as described in
the [Data API](data-api.md). Full OAuth 2.0/2.1 authorization is not part of
phase 1.

---

## 6. Limits and current scope

- Rate limiting, quotas, concurrency limits, token expiry, project scope and
  request telemetry are the existing `DataApi` controls; MCP does not bypass
  them.
- Tool arguments are bounded in the registry schemas and again in the executor.
- `tools/list` is not paginated because the phase-1 tool count is small and
  `listChanged` is `false`.
- No SSE stream, resumability tokens, `resources/*`, `prompts/*`, sampling,
  roots, or server-to-client requests are implemented.
- Webhooks, API analytics, extension permissions and existing system health
  sources are reused rather than duplicated. A full webhook event simulator,
  retry manager, application registration, OAuth server, API version
  management, SDK generator and extension marketplace remain later Developer
  Platform phases.
- Manual device verification remains `NOT VERIFIED` unless the app is exercised
  on a real Android device.

## 7. Host-executable regression tests

`app/src/test/java/com/yadaventerprise/phoneserver/mcp/` contains pure JVM
tests for lifecycle, JSON-RPC errors, notification handling, tool visibility,
action-specific permission gating, confirmation hashing, origin validation and
settings serialization. They do not require Robolectric and run on the Linux
aarch64 build host. Robolectric-backed endpoint tests still self-skip on this
host via `DataTestSupport.assumeRobolectricRuntimeSupported()`.
