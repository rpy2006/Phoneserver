# Hosting API

All routes are under `/api/v1/hosting` and are dispatched by `DataApi.dispatch` into `network/http/HostingApi.java`. Normal `/api/v1` authentication (admin password or bearer token) applies; `/api/v1/hosting` is never exposed as an unauthenticated public route.

Responses never contain environment variable **values** or GitHub tokens. Deployment objects include an `envKeys` array only.

## Permissions

| Operation | Requirement |
| --- | --- |
| Overview, runtimes, events, inspect, read deployment/list/logs/events | `SYSTEM_READ` or admin |
| Credentials, create/patch/delete/deploy/redeploy/cancel/stop/recover/proxy | admin + `SYSTEM_WRITE` |

`requireAdmin` rejects non-admin tokens even when they hold `SYSTEM_WRITE`.

## Endpoints

| Method | Path | Description |
| --- | --- | --- |
| `GET` | `/api/v1/hosting` | Overview: `deployments`, `runtimes`, `hasGitHubToken`, `events`, `credentialsUrl` |
| `GET` | `/api/v1/hosting/runtimes` | Prepared runtime adapter status (ABI compatibility, availability, install/build capability, project types, requirements) |
| `GET` | `/api/v1/hosting/events` | Recent redacted lifecycle events (up to 100) |
| `GET` | `/api/v1/hosting/credentials` | `hasGitHubToken` boolean only |
| `POST` | `/api/v1/hosting/credentials` | Store a format-validated GitHub token encrypted with Android Keystore: `{"token":"ghp_..."}` |
| `DELETE` | `/api/v1/hosting/credentials` | Remove the stored token |
| `POST` | `/api/v1/hosting/inspect` | Resolve repository metadata, branches and latest commit for `{"repoUrl":"...","branch":"..."}` |
| `POST` | `/api/v1/hosting/recover` | Reconcile in-flight and dead backend deployments after restart |
| `GET` | `/api/v1/hosting/deployments` | List public deployment summaries |
| `POST` | `/api/v1/hosting/deployments` | Create and optionally start a deployment |
| `GET` | `/api/v1/hosting/deployments/{id}` | Public config, `events`, redacted `logs`, `siteUrl` |
| `PATCH` | `/api/v1/hosting/deployments/{id}` | Update `approved`, `branch`, `sourceDir`, `buildCommand`, `startCommand`, `visibility`, `env` (existing env values are preserved unless replaced) |
| `DELETE` | `/api/v1/hosting/deployments/{id}` | Stop the process, remove proxy rule, delete config |
| `POST` | `/api/v1/hosting/deployments/{id}/deploy` or `/redeploy` | Start a new deployment asynchronously (`202`) |
| `POST` | `/api/v1/hosting/deployments/{id}/cancel` | Cancel an in-flight deployment |
| `POST` | `/api/v1/hosting/deployments/{id}/stop` | Stop a running backend process |
| `GET` | `/api/v1/hosting/deployments/{id}/logs?limit=100` | Redacted logs |
| `GET` | `/api/v1/hosting/deployments/{id}/events` | Lifecycle transitions for one deployment |
| `POST` | `/api/v1/hosting/deployments/{id}/proxy` | `{"enable":true}` prepares a disabled-by-default reverse-proxy rule; `{"enable":false}` removes it |

## Create deployment body

```json
{
  "repoUrl": "https://github.com/owner/repository",
  "branch": "main",
  "sourceDir": "",
  "visibility": "public",
  "startNow": true,
  "approved": false,
  "saveToken": false,
  "token": "",
  "env": { "EXAMPLE_KEY": "value" }
}
```

Only `https://github.com/` URLs are accepted. `visibility` is normalized to `public`, `password` or `private` (matching `WebsiteHostingPolicy`). `PORT` is set automatically to the allocated internal port. For private repositories, pass a token once with `saveToken: true` or store it under `/credentials`; an explicit token overrides the saved one for that request.

## Public deployment object

```json
{
  "id": "dpl_0123456789abcdef",
  "projectName": "owner/repository",
  "repoUrl": "https://github.com/owner/repository",
  "branch": "main",
  "commitHash": "0123456789abcdef0123456789abcdef01234567",
  "sourceDir": "",
  "buildDir": "",
  "runtime": "python",
  "runtimeVersion": "",
  "buildCommand": "",
  "startCommand": "python app.py",
  "internalPort": 19042,
  "projectKind": "BACKEND",
  "framework": "Python",
  "visibility": "public",
  "hostedSiteSlug": "gh-01234567",
  "proxyHost": "",
  "approved": false,
  "status": "QUEUED",
  "lastError": "",
  "createdAt": 0,
  "updatedAt": 0,
  "envKeys": ["PORT", "EXAMPLE_KEY"]
}
```

Static sites are available at `/sites/{hostedSiteSlug}/` once `status` is `RUNNING`, subject to the site's visibility/password policy. See [GitHub Repository Hosting](../features/github-hosting.md) for lifecycle, runtime compatibility and security details.
