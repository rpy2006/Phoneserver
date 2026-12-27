# Platform compatibility & setup

## Navigation

- [Documentation index](../README.md)
- [Configuration](configuration.md)
- [Feature overview](../features/overview.md)
- [Ad Network Manager](../features/ad-network.md)

This project targets **Android** (the app) and is built with the existing
Gradle/AGP setup. The storage layer itself is plain Java + Android SQLite and
runs on the device.

## Device / runtime requirements

- Android API 24+ (unchanged from the existing project).
- A network interface the clients can reach; the server binds port **8080**
  (`ServerService.PORT`).
- Full storage access (`MANAGE_EXTERNAL_STORAGE` / all-files access) is only
  needed for the pre-existing shared-storage browsing features. The new data
  platform defaults to an **app-private** data root and does not require it.

## Build environment

- A JDK supported by Gradle 9 (the test environment used JDK 21), Gradle wrapper 9.0.0, Android Gradle Plugin 8.5.2, Java source/target 11.
- `local.properties` must point at an Android SDK
  (`sdk.dir=/path/to/android-sdk`). It is git-ignored and intentionally **not**
  part of the update archive.
- Build commands:

  ```bash
  sh gradlew :app:assembleDebug
  sh gradlew :app:testDebugUnitTest
  ```

## Dependencies and native support

`app/build.gradle` declares AndroidX (appcompat 1.4.2, biometric 1.1.0,
recyclerview 1.2.1, core 1.9.0, viewpager2 1.1.0), Material 1.9.0, and ZXing
(core 3.5.2, zxing-android-embedded 4.3.0 for QR scanning/generation). Test
dependencies are JUnit 4.13.2, `org.json:json:20231013`, and Robolectric 4.14.1.
SQLite is the device's built-in SQLite; no external database server is required.

The build targets only the `arm64-v8a` ABI (`abiFilters "arm64-v8a"`). The only
bundled native library is the optional, SHA-256-pinned `libngrok_agent.so`.
Debug builds use the checked-in `app/debug.keystore`; release builds have
`minifyEnabled false`. Build variants: `debug` and `release`.

Required manifest permissions: `INTERNET`, `ACCESS_WIFI_STATE`,
`ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`,
`POST_NOTIFICATIONS`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `USE_BIOMETRIC`,
plus storage/media permissions (`READ/WRITE_EXTERNAL_STORAGE` where applicable,
`MANAGE_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`).

## Host architecture note (tests)

Robolectric runs Android code on the host JVM. Its SQLite backend requires a
**native** library and ships binaries only for:

| OS | Architectures |
|---|---|
| Linux | x86_64 |
| Windows | x86_64 |
| macOS | x86_64, arm64 (Apple Silicon) |

There is **no Linux/aarch64** build of Robolectric's native runtime (verified
against `nativeruntime-dist-compat` 1.0.16 … 1.0.19) nor of its legacy
`sqlite4java` fallback. On a Linux/aarch64 host JVM (for example an
`aarch64` Linux container or an on-device JDK), Robolectric cannot open a
database and the DB-backed tests are skipped by
`DataTestSupport.assumeRobolectricRuntimeSupported()`.

Consequences:

- **Pure-JVM tests** (path/SQL/MIME/token/rate-limit/storage-layout/backup
  archive) run on any host, including Linux/aarch64.
- **Robolectric tests** run on x86_64 Linux/Windows and on x86_64/arm64 macOS
  (the usual developer/CI machines). They are skipped on Linux/aarch64 with an
  explicit reason rather than failing.
- The **app itself** is unaffected: on a real Android device the platform uses
  the device's own SQLite.

The `--warning-mode all` Gradle hint and the "Deprecated Gradle features" notice
come from the existing build setup (Gradle 9 deprecations) and are unrelated to
this change.

## Ad network runtime

- The ad network is optional and uses a **second port, 8090** (`AdNetworkManager.PORT`). The main file server remains on 8080.
- It requires no new dependency, permission or storage grant: ad data is an encrypted JSON file, creative images live in app-private storage, and the dashboard is plain HTML/CSS/JS.
- The dashboard needs a browser with JavaScript enabled. It is served with a strict self-only CSP, so modified assets must not introduce inline scripts/styles/handlers.
- Client pages that embed the SDK need a **hostname** matching the registered site domain. Bare IP hosts are rejected by design; `localhost` is accepted as a special case.
- HTTPS client pages require `public_base_url` to be an HTTPS URL for the ad server, or the browser blocks `/sdk.js` as mixed content. The page's own CSP must also allow the ad-server origin in `script-src`, `img-src` and `connect-src`.
- Ad data is app-private (`files/adnet/adnet.json`, `files/adnet/geo.csv`, `files/adnet/creatives/`) and is not covered by the `/api/v1` data-platform backup format.

See [Ad Network Manager](../features/ad-network.md).
