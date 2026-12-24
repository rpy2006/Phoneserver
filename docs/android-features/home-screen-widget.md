# Home-Screen Widget: Live Monitoring, Addresses and Hosted Websites

The PhoneServer home-screen widget was upgraded from a status-only control into a live monitor with real RAM and network graphs, real address and HTTPS details, and independently tappable hosted-website links. It keeps the existing Java/XML `AppWidgetProvider` + `RemoteViews` architecture, adds no dependencies, uses no custom `View` inside `RemoteViews`, and adds no background polling loop.

## Layouts and resizing

`server_status_widget_info.xml` declares `updatePeriodMillis="0"`, `resizeMode="horizontal|vertical"`, `targetCellWidth="2"`, `targetCellHeight="2"`, and `minWidth="180dp"` / `minHeight="110dp"`. `ServerStatusWidgetProvider.sizeFromOptions()` reads `OPTION_APPWIDGET_MIN_WIDTH` and `OPTION_APPWIDGET_MIN_HEIGHT` from each widget instance's options and picks one of three `RemoteViews` layouts:

| Size | Typical cell size | Content |
| --- | --- | --- |
| Compact (`widget_server_status.xml`) | 2×2 | Real status, LAN address/port, RAM percentage, Start / Stop / Open |
| Medium (`widget_server_status_medium.xml`) | 4×2 | Status, LAN address/port, configured remote host, HTTPS status, used/total RAM and %, device-wide ↓/↑ rates, PhoneServer ↓/↑ rates, active clients, uptime, Start / Stop / Copy IP / Open |
| Large (`widget_server_status_large.xml`) | 4×4 | Everything in medium plus active transfers, RAM history graph, device traffic history graph, hosted-website links (up to 3 rows plus a "+N more" link) and the same controls |

Each widget instance is updated independently from its own options, so multiple widgets of different sizes can coexist. Tap anywhere on the widget body to request a manual refresh; tap the address row or **Copy IP** to copy the real address; tap **Open** for the app; tap a hosted-website row for that site's URL.

## Real data sources

All displayed numbers come from existing device or repository readings. Nothing is simulated, randomized, or hardcoded:

- **RAM:** `ActivityManager.getMemoryInfo()` (`totalMem`, `availMem`) via `WidgetMetricsCollector`. Displays percentage plus used / total formatted as KB/MB/GB. When unavailable it shows `RAM unavailable`.
- **Device-wide traffic:** `DeviceStats.getNetworkReading()` → `TrafficStats.getTotalRxBytes()` / `getTotalTxBytes()`. Two cumulative readings separated by at least `MIN_SAMPLE_INTERVAL_MS` (5 s) produce real `deviceRxBps` / `deviceTxBps`. Rates are formatted as MB/s, KB/s, or B/s; missing/unsupported readings show `Unavailable`.
- **PhoneServer-specific traffic:** `ServerStats.getBytesUp()` / `getBytesDown()` while `ServerService.isServerRunning()`, using the same cumulative-delta calculation. Clearly labelled `PhoneServer ↓/↑` so it is never confused with device-wide `Device ↓/↑`. Server stats reset on start, so baselines are dropped when stopped or when counters decrease.
- **Clients and uptime:** `ServerStats.getActiveClientCount()` and `ServerService.getUptimeMillis()`.
- **Active transfers:** `TransferStore.list()` running/queued entries, with a truncated sanitized name of the first active transfer.
- **Addresses and HTTPS:** `NetworkUtils.getLocalIpAddress()` + `ServerService.PORT` for LAN `ip:port`, `HttpsConfigStore` for HTTPS enabled/port and configured `publicUrl`, `ServerService.isHttpsRunning()` for real HTTPS status, and `DdnsStore` for a configured DDNS hostname. `phoneserver.local` is never advertised as a guaranteed reachable address; remote hosts are labelled `(unverified)` and are only shown if actually configured.
- **Hosted websites:** `WebsiteHostingStore.sites()` (enabled entries only), `HostedSite.urlPath()` (`/sites/<slug>/`) and `WidgetAddressProvider.siteUrl()`. Availability text (`HTTP <status>`) is shown only when a matching real `WebsiteAccessEntry` exists in `WebsiteHostingStore.accessLog()`; no active probing or synthetic health status is performed. Disabled hosting or unreachable sites produce no fake URL or status.

## Graphs and battery behavior

`WidgetMonitorStore` persists at most `MAX_SAMPLES = 48` samples and the last cumulative traffic baselines in encrypted/atomic `<filesDir>/system/widget-monitor-state.json`, with `SecurityPaths.restrict()` applied. `WidgetMetricsCollector.collect()` is throttled to one real sample per 5 seconds and rejects rate deltas longer than `MAX_RATE_WINDOW_MS` (10 minutes), so stale baselines never produce bogus rates.

`WidgetGraphRenderer` draws compact `360×104` ARGB bitmaps with `Canvas`/`Paint` and supplies them through `RemoteViews.setImageViewBitmap()`:

- RAM history: 0–100% line and fill from real `ramPercent` samples.
- Traffic history: device-wide download (`DL`, green) and upload (`UL`, amber) lines scaled to the observed peak from real `deviceRxBps` / `deviceTxBps` samples.

With fewer than two valid samples, the graph shows `RAM data unavailable` / `Traffic data unavailable` or `Collecting ... samples` instead of fabricated points.

There is no `AlarmManager`, `Handler` polling loop, or increased `updatePeriodMillis`. `ServerService.refreshExternalControls()` calls `ServerStatusWidgetProvider.updateAll()` on server status transitions and widget actions call it after taps; one sample is collected per `updateAll` pass and shared across all installed widget instances. `widgetUpdateCount` and tap diagnostics are recorded in the existing sanitized `ControlSurfaceStateStore`.

## Intents and privacy

- Start/Stop broadcasts (`ACTION_WIDGET_START`, `ACTION_WIDGET_STOP`) route through `ForegroundStartHelper.startServer(context, true)` / `stopServer(context)`, matching the app and Quick Settings tile.
- `ACTION_WIDGET_COPY` copies the real dashboard URL (or LAN address) to the clipboard via `ClipData.newPlainText()`.
- `ACTION_WIDGET_OPEN_DASHBOARD` and each hosted-site row use `WidgetBrowserIntent.build()`: an explicit `Intent.ACTION_VIEW` with `CATEGORY_BROWSABLE`, `FLAG_ACTIVITY_NEW_TASK`, and a browser package resolved via `PackageManager.queryIntentActivities()`. Only `http://` and `https://` origins with a valid host and no userinfo are accepted; `javascript:`, `file:`, and malformed URLs are rejected.
- Diagnostics store no credentials, tokens, private keys, biometric data, or file contents. Website availability strings contain only HTTP status codes, never addresses or user identifiers.

## Settings screen

**Settings → Advanced Android Features → Home-Screen Widgets** (`HomeScreenWidgetsActivity`) shows real status, installed widget instance count, refresh/tap counters, sanitized last blocked start, monitor sample count and span, last RAM and device ↓/↑ readings, local port, HTTPS status, manual Start/Stop/Refresh buttons, and placement/resizing guidance.

## Android limitations

- Android 12+ background foreground-service start limits, Doze, App Standby, and manufacturer battery restrictions can still refuse or delay Start from a widget; open PhoneServer to retry and check Foreground Service diagnostics.
- Launchers control widget placement, resizing, and remote views refresh timing; some launchers restrict large widgets or updates.
- `TrafficStats.getTotalRxBytes()` / `getTotalTxBytes()` are device-wide; on some devices they are unsupported or reset. When unsupported, device-wide rates and the traffic graph report unavailability rather than invented numbers.
- LAN addresses are only valid on the same local network; configured remote hosts and public URLs depend on the user's own DDNS, reverse proxy, or tunnel setup. HTTPS with a self-signed certificate may still require user trust in the browser.
- Hosted sites are served by the local PhoneServer HTTP(S) listener; availability text reflects past access-log results only, not a live external probe.

## Verification status

### Automated

- Gradle compile, unit tests, lint, and `assembleDebug` are run on the build host; `WidgetLiveMonitoringTest` and `ServerStatusWidgetProviderTest` cover RAM accuracy, device rate math, throttle behavior, rate formatting, size/layout selection, hosted-site URLs and availability, browser intent safety, graph bitmap rendering, and copy/dashboard actions.
- `python3 scripts/check_docs.py` validates canonical documentation links.
- DB-backed Robolectric tests remain environment-skipped on Linux/aarch64 (SQLite native library limitation) and must remain passing on supported x86_64/macOS/Windows hosts or emulators.

### Requires a physical device

- Place 2×2, 4×2, and 4×4 widget instances on a launcher, resize between them, and verify all rows fit without clipping.
- Confirm RAM percentage against Android's memory usage, device-wide and PhoneServer ↓/↑ rates against live transfers, and graph smoothness across network changes.
- Configure multiple hosted websites, tap each row to open in a browser, confirm HTTP(S) URL choice, and test disabled/missing/unreachable sites and the "+N more" link.
- Test Copy IP / Copy address, Open dashboard, Start/Stop under Android 12+ background-start restrictions, multiple widget instances, and battery impact over a full day.
