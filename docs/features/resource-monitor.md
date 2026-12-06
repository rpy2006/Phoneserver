# Resource Monitor

PhoneServer includes a native Resource Monitor dashboard for device/app metrics that are available through Android system APIs.

## Metrics
- **CPU**: app/process CPU usage percent and 1-minute load average where available (`/proc/loadavg`).
- **Memory**: total/used/available RAM, RAM usage percent, and PhoneServer app memory (PSS).
- **Storage**: total/available/used data volume, storage usage percent, and PhoneServer data folder usage estimate.
- **Battery/thermal**: battery percent, charging status, battery temperature, thermal status (Android Q+; reported as not supported/unavailable otherwise).
- **Network**: upload/download speed (from `TrafficStats` deltas), total transferred bytes, active PhoneServer client connections, connectivity type/status.

## Dashboard
- Live metric cards.
- History charts (Sparkline views) for CPU, RAM, storage, and network traffic.
- Recent history list.
- Configurable refresh interval (5–300 seconds).
- Configurable warning thresholds (CPU/RAM/storage/battery temperature).
- Manual refresh and clear-history actions.

## Alerts
- Optional local notifications when configured thresholds are exceeded.
- Notifications are rate-limited to avoid noisy repeats.

## Storage
- Settings and sampled history are stored as JSON under app private `files/system/` (encrypted atomic JSON files).
- History is bounded (max 120 samples).

## Limitations
- Whole-device CPU percent is not reliably available to normal Android apps; the monitor uses `/proc/stat` when readable and falls back to PhoneServer process CPU.
- Active connections are PhoneServer active clients tracked by `ServerStats` (not system-wide socket enumeration).
- Network totals/speeds depend on `TrafficStats` support on the device.
- Thermal status is only available on supported Android versions/devices.
- Monitoring runs only while the Resource Monitor screen is active (to avoid background battery drain); it samples off the main thread.
