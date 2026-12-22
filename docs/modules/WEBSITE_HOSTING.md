# Website Hosting (Phase 2)

Managed multi-site static hosting under the existing website folder. Legacy `/`
and website-asset serving remain active until multi-site hosting is enabled and
a default site is chosen.

## Reused foundations

- `ContentStore.getWebsiteDir` — existing website data root.
- `PathGuard.safeResolve` / `PathGuard.isInside` — canonical containment checks
  against traversal and symlink escapes.
- `AtomicFile.tempFile` / `publish`, `SecurityPaths.restrict` — atomic,
  restricted writes.
- `SimpleHttpServer.isAuthorizedForSite` / `writeResponse`,
  `TokenStore` / `TokenPolicy`, `ZeroTrustPipeline`, `RateLimiter`.

## Behaviour

- `WebsiteHostingConfig`: `enabled` (default false), `defaultSiteId`,
  `maxSites` (1–32), `maxAssetBytes` (4 KiB–1 MiB, default 256 KiB),
  `maxLog` (20–300). Never returned with secrets or client IPs.
- `HostedSite`: `id`, lowercase slug (`[a-z0-9][a-z0-9-]*`), `name`, `visibility`
  (`public` | `password` | `private`), `enabled`, `requestCount`. Each new site
  gets an escaped HTML starter `index.html`.
- Assets live in `<websiteDir>/sites/<slug>/` and are limited to 100 files per
  site, an allow-listed extension set (`html`, `htm`, `css`, `js`, `json`, `txt`,
  `md`, `png`, `jpg`, `jpeg`, `gif`, `webp`, `ico`, `woff`, `woff2`, `mp3`, `mp4`,
  `ogg`, `wav`) and paths with no hidden/dot segments.
- Visibility: `public` serves freely; `password` reuses HTTP Basic/token auth
  (`401` + `WWW-Authenticate`); `private` requires an **admin** token or admin
  Basic auth (`403`). Denied requests are recorded in `ZeroTrustPipeline`.
- Responses include `X-Content-Type-Options: nosniff`, `Cache-Control: no-store`,
  `Referrer-Policy: no-referrer` and a restrictive CSP
  (`script-src 'self'`, `connect-src 'none'`, `form-action 'none'`,
  `frame-ancestors 'none'`) so hosted scripts cannot call PhoneServer APIs
  using ambient credentials.
- Per-IP site request limiter (300/min) plus bounded, redacted access history.

## HTTP routes

| Route | Description |
| --- | --- |
| `/` | Serves the configured default site when enabled, otherwise the legacy website. |
| `/sites/{slug}/` or `/sites/{slug}/{asset}` | Serves site assets with visibility checks. |

## API (`/api/v1/modules`)

| Method | Path | Permission | Description |
| --- | --- | --- | --- |
| GET | `/api/v1/modules/website?limit=50` | `system.read` | Config, sites and redacted access log. |
| PATCH | `/api/v1/modules/website` | `system.write` | Update hosting config / default site. |
| POST | `/api/v1/modules/website/sites` | `system.write` | Create a site (`slug`, `name`, `visibility`). |
| PATCH/DELETE | `/api/v1/modules/website/sites/{id}` | `system.write` / admin | Edit metadata or delete site + folder. |
| GET/POST/DELETE | `/api/v1/modules/website/sites/{id}/files` | `system.read` / `system.write` / admin | List, upload (`path`, `content` or `contentBase64`), delete assets. |
| DELETE | `/api/v1/modules/website/log` | admin | Clear access log. |

`index.html` cannot be deleted through the asset API.

## UI

Navigation drawer → **Modules** → **Website Hosting**: enable/disable and default
site, site creation with visibility, asset editor and file list, recent access.

## Tests

`WebsiteHostingModuleTest` (Robolectric): slug/path/extension validation,
traversal rejection, starter page, asset write/list/delete, config clamping,
redacted access history.
