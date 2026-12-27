# GitHub Repository Hosting

GitHub hosting imports a public or private GitHub repository, detects its project type, and publishes static websites through the existing `WebsiteHostingStore` at `/sites/{slug}/`. Dynamic backends are supported only when the device already has a verified Android-compatible runtime and the administrator explicitly approves the build/start commands.

This is an on-device feature inside the existing PhoneServer process and `ServerService`. It does not create a second HTTP server or background service, does not use SQL, and does not download or install runtimes automatically.

## Screens and navigation

All nine screens live in `ui/hosting/` and are reachable from the navigation drawer under **GitHub Hosting**:

| Screen | Purpose |
| --- | --- |
| Hosting Dashboard (`HostingDashboardActivity`) | Overview, runtime status, saved GitHub credential state, recovery action |
| Import Repository (`ImportRepositoryActivity`) | Repository URL, branch/commit preview, optional credentials |
| Repository Configuration (`RepositoryConfigurationActivity`) | Branch, source subdirectory, visibility, environment variables, approval |
| Build & Deployment Progress (`DeploymentProgressActivity`) | Live lifecycle state, transition events, cancel/redeploy |
| My Deployments (`MyDeploymentsActivity`) | Saved deployments, status, published links |
| Deployment Details (`DeploymentDetailsActivity`) | Metadata, events, proxy opt-in, start/stop/delete |
| Runtime Management (`RuntimeManagementActivity`) | Prepared adapters, Android ABI compatibility, availability status |
| Deployment Logs (`DeploymentLogsActivity`) | Redacted build/process log viewer |
| Environment Variables (`EnvironmentVariablesActivity`) | Edit variable names and values for one deployment |

The layout follows the forest-green rounded-card light/dark theme used across the app. Progress states and errors are read from persisted deployment events and logs, not simulated.

## Architecture

`data/hosting/` contains the hosting modules:

- `GitRepositoryManager` — GitHub URL parsing, branch/commit/API metadata, ZIP URL construction, token format validation.
- `RepositoryDownloader` — bounded download with cancellation.
- `RepositoryValidator` — ZIP path-traversal, symlink, entry-count, compression-ratio and size checks plus safe extraction.
- `ProjectDetector` — manifest/content detection and classification into `STATIC`, `FRONTEND_BUILD` or `BACKEND`.
- `DeploymentManager` — lifecycle orchestration, static publishing, rollback snapshots, cancellation, restart recovery, proxy opt-in.
- `BuildManager` and `ProcessManager` — approved, bounded command execution with cancellation, resource caps and process limits.
- `DeploymentStorage` — encrypted JSON configs, transition events, port allocation, Keystore-encrypted GitHub token.
- `DeploymentConfig` — per-deployment configuration and safe public JSON projection (`envKeys` only).
- `DeploymentLogger` — bounded, secret-redacted per-deployment logs.
- `DeploymentRecoveryManager` — called once from `ServerService.startServer` to reconcile interrupted deployments and dead backend processes.
- `runtime/` — `RuntimeAdapter`, `AbstractRuntimeAdapter`, nine concrete adapters, `RuntimeRegistry`, `RuntimeManager`.

`network/http/HostingApi.java` serves `/api/v1/hosting` through `DataApi.dispatch`. Static output is published into the existing `WebsiteHostingStore` and served by `SimpleHttpServer` at `/sites/{slug}/`; dynamic backends bind an independent loopback port in `19000–19999` and are reverse-proxied only on explicit opt-in.

### Project detection

`ProjectDetector` inspects the selected source subdirectory (default: repository root) for manifests and files:

- **Static (`STATIC`)**: `index.html` with CSS/JS/assets — published immediately, no build or runtime needed.
- **Frontend build (`FRONTEND_BUILD`)**: TypeScript, React, Vue, Angular, Svelte, Next.js/Nuxt/Astro manifests and Node.js frontend `package.json` scripts — production output (`dist` or `build`) is published as a static site, or the approved build command is run first.
- **Backend (`BACKEND`)**: Node.js, Express, NestJS, Python, Django, Flask, FastAPI, PHP, Laravel, Symfony, WordPress, Java, Spring Boot, Go, Ruby on Rails, .NET, Rust — requires explicit approval and a verified Android-compatible runtime.

Detection from a manifest is **not** a claim that the runtime exists on the device. `RuntimeManager.checkUsable` blocks startup unless the adapter reports `AVAILABLE`.

## Deployment lifecycle

Every state change is persisted with a timestamp and redacted reason in `deployment-events.json`:

`QUEUED → DOWNLOADING → VALIDATING → DETECTING → (INSTALLING_DEPENDENCIES) → (BUILDING) → (STARTING) → RUNNING`

Terminal or recovery states: `FAILED`, `STOPPED`, `CANCELLED`, `ROLLING_BACK`.

- Cancellation is checked between stages and during downloads, extraction, and builds.
- Failures record a redacted `lastError` and a log entry; no secret values are persisted in plaintext events.
- On app restart, `DeploymentRecoveryManager` marks interrupted in-flight deployments `STOPPED` with reason `Interrupted by app restart` and stops backend configs whose process is no longer alive. Redeploy resumes from the saved configuration.
- Static redeploys snapshot the previous site directory under `files/hosting/backups/` before replacing allowed assets.

## Runtime compatibility and installation requirements

The common `RuntimeAdapter` interface declares name/version, Android ABI compatibility, availability/install status, dependency-install capability, build capability, start/stop commands, health check, supported project types, and resource requirements. `RuntimeRegistry` prepares adapters for `static`, `nodejs`, `python`, `php`, `java`, `go`, `ruby`, `dotnet`, and `rust`.

`AbstractRuntimeAdapter` reports `AVAILABLE` **only** when all of these are true:

1. A candidate executable exists in app-private `files/runtimes/<id>/bin/<binary>` or `files/runtimes/<binary>`, or in an explicitly listed Android-compatible path such as `/data/data/com.termux/files/usr/bin`.
2. The file is an executable little-endian 64-bit ARM (`ELFCLASS64`, `EM_AARCH64`) ELF — not an x86_64 desktop binary or a shell script.
3. A bounded `--version` probe succeeds with a non-empty, redacted version string.

Generic `System.getenv("PATH")` scanning is deliberately disabled so a desktop build host cannot falsely report runtimes as available. No arbitrary binaries, installers, or package managers are executed automatically; `canInstallDependencies()` is `false` for external adapters.

**Practical consequence:** on a stock Android device with no user-supplied arm64 Android binaries, **static sites and pre-built static frontend output work**, while backend frameworks and frontend build commands are detected and configured but refused with a clear `UNAVAILABLE` status. To enable one, place a verified arm64 Android ELF binary plus its Android-compatible libraries in the app-private runtime directory yourself (or use a compatible Termux installation where supported), then reload Runtime Management. Desktop Linux binaries from a PC will not run on Android.

## Security model

- Only `https://github.com/` URLs are accepted; branches, subdirectory paths, deployment IDs, and environment variable names are strictly validated.
- Private repositories use a GitHub personal access token entered by the administrator, encrypted at rest through `SecuritySecretStore.BOX` (Android Keystore) and passed only in the download/API Authorization header. Tokens are never written to configs, logs, URLs, event reasons, or API responses; responses report only `hasGitHubToken`.
- ZIP extraction rejects `../` traversal, absolute paths, symlinks, duplicate/overlong entries, and decompression bombs; extracted source stays inside the deployment release directory.
- Static publishing copies only allow-listed web asset extensions from `WebsiteHostingPolicy`, skips hidden files (`.env`, `.git`), and enforces file count/size caps. Private and password-protected visibility are preserved in `WebsiteHostingStore`.
- Non-static deployments require `approved = true`, reject shell metacharacters in commands, resolve `${PORT}` to the allocated internal loopback port, and require a verified arm64 runtime. No npm/pip/composer/cargo/maven script runs automatically.
- Process execution is bounded by timeout, output cap, process cap, and loopback binding. Health checks probe `127.0.0.1:<internalPort>`.
- Reverse-proxy rules are disabled by default and created only via the explicit `/api/v1/hosting/deployments/{id}/proxy` opt-in. `/admin` is never exposed through public tunnels by default, and local LAN access remains independent of Tailscale or ngrok.
- API responses use `DeploymentConfig.toPublicJson()`: environment **keys** are listed, values and credentials never are. `SecretRedactor` scrubs known env values and token patterns from events and logs.

## API and tests

See [Hosting API](../api/hosting-api.md) for endpoints and permission requirements.

Hosting unit and Robolectric integration tests live in `app/src/test/java/com/yadaventerprise/phoneserver/data/hosting/` and `app/src/test/java/com/yadaventerprise/phoneserver/network/http/HostingApiTest.java`, covering URL/branch parsing, malicious archive rejection, detection, encrypted storage, port conflicts, static publishing through the existing HTTP server, cancellation, restart recovery, proxy opt-in, admin/RBAC checks, and secret redaction.

## Known limitations

- Backend runtimes and frontend build tools are unavailable until the user supplies verified arm64 Android ELF binaries; dependency installation is not provided.
- Branch ZIP downloads are used; the recorded commit hash documents the inspected commit and is checked on redeploy rather than checking out an arbitrary commit archive.
- Deployment ports are loopback-only (`127.0.0.1`, `19000–19999`) and service ports (`8080`, `8443`, `8090`, `4040`) are reserved.
- Resource limits (CPU/memory) are best-effort on Android; the OS may terminate long-running or memory-heavy child processes.
