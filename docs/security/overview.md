# Security overview

This page summarizes the security controls that are present in the current code. For the audit findings and fixes, see [Security audit](audit.md).

## Navigation

- [Documentation index](../README.md)
- [Configuration](../getting-started/configuration.md)
- [HTTP API](../api/http-api.md)
- [Data API](../api/data-api.md)
- [Security audit](audit.md)

## Network boundary

The main HTTP server listens on `8080`; the optional HTTPS listener uses `8443` by default. There is no automatic redirect from HTTP to HTTPS. The opt-in ad server is separate on `8090` and has no TLS support of its own, so expose it only on a trusted network or behind a TLS-terminating proxy.

Remote access is gated by the `allow_remote_access` setting. Public share links require an HTTPS public origin; local links remain on HTTP when only the generated self-signed certificate is available. The separate `/api/v1/remote` management surface is disabled by default, requires HTTPS for non-loopback clients, uses one-time bearer sessions and owner-approved QR pairing, and keeps remote file access and server control off until explicitly enabled. See [Remote access and management](../features/remote-access.md).

## Authentication

- File API and WebDAV accept `X-Auth-Password`, HTTP Basic, or `Authorization: Bearer <token>` (legacy `?pw=` requires explicit opt-in).
- `/status`, `/status/page` (when enabled), and the hosted website are public; hosted sites under `/sites/<slug>/...` follow their configured visibility.
- `/api/v1` requires authentication except `GET /health`, CORS preflight, and the public remote login/pairing-request/pairing-status endpoints. Accepted credentials are an admin access password (when configured) or a bearer token with the required policy; `/api/v1/remote/*` also accepts remote session bearer tokens.
- Admin-only routes require `auth.admin` (admin token policy or password-authenticated admin), with additional permission checks per endpoint.
- When no access password is configured, password-admin access to `/api/v1` is refused; a bearer token must be created from the app UI.
- Password checks also accept the basic-auth password form used by WebDAV clients.

Token records are hashed and scoped by permissions. See [Data API](../api/data-api.md) for token routes and permission names.

## Request hardening

`SimpleHttpServer` enforces limits on header line length, header count, socket read timeout, concurrent clients, and request bodies. Upload paths are normalized and rejected when they escape the intended root. Response content is escaped where user-controlled file names or paths are rendered.

## Storage and secrets

Settings, tokens, sharing state, TLS configuration, and mail data are app-private. Mail passwords are encrypted with a per-account Android Keystore AES/GCM key; ad-network and mail JSON stores use encryption at rest. Passwords and secrets are not returned by APIs or logged in plaintext.

See [Storage layout](../architecture/storage.md).

## Mail security

PhoneServer is a mail client, not a mail server. It requires an external SMTP/IMAP provider, TLS or STARTTLS, and password/app-password authentication. It does not support OAuth2, POP3, unencrypted mail, or trusting self-signed/untrusted certificates. Credentials are verified before an account is saved.

See [Email setup](../getting-started/email-setup.md) and [Mail client](../features/mail.md).

## Deployment guidance

- Use a CA-signed certificate or a trusted HTTPS reverse proxy when exposing any service beyond the local network.
- Keep `allow_remote_access`, ad network, and share links disabled unless needed.
- Rotate bearer tokens and mail app passwords when a device is lost or a user changes role.
- Do not place credentials in custom JSON endpoints, website files, screenshots, or docs.
- Backups contain sensitive state; store them only in trusted locations.

## Verification status

Security fixes have automated regression coverage in the unit-test suite, but this page is not a penetration-test or production-certification claim.

Latest documented full project verification (Phase 4, 2026-12-23, aarch64 Linux build host, not re-run in this docs pass): `716` tests, `237` skipped, `0` failures, `0` errors; `:app:lintDebug` reported 0 errors (warnings only). The skipped DB-backed Robolectric tests require a supported x86_64/macOS/Windows host or compatible emulator. See [Documentation verification](../reports/documentation-verification.md).
