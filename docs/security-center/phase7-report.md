# Phase 7 implementation report — abuse controls and notifications

Date: 2026-12-19
Status: implemented, built and tested.

## Scope

Existing intrusion detection already recorded events and IP blocks, but the
failure streaks that decide when to block were held only in memory, remote login
had its own separate in-memory counter, and the notification policy flags were
never applied to device notifications. This phase closes those gaps without
adding a second detection engine or duplicate settings.

## Delivered code

| File | Change |
|---|---|
| `data/security/AbuseCounterStore.java` | New encrypted, bounded store of failure timestamps keyed by category and IP. Counters survive process restarts, are pruned by age/count, and hold no credentials, tokens or secrets. |
| `data/security/SecurityPaths.java` | New `abuseCounters()` path in the app-private security directory. |
| `data/security/IntrusionDetector.java` | Auth-failure and suspicious-probe streaks now use the persistent store; RemoteApi no longer has a private lockout map. Events carry explainable detail (count, window, threshold, whether an IP was blocked). Alert decisions also emit a device notification. |
| `network/http/RemoteApi.java` | Remote login lockout (10 failures / 10 minutes) uses `AbuseCounterStore`, so a restart cannot clear a brute-force streak. Successful login clears the streak. |
| `service/SystemNotifier.java` | New `securityEvent()` that respects the existing `SecuritySettings` toggles, minimum severity and hourly cap; opens the Security Center and never logs secret material. |
| `ui/security/SecurityEventAdapter.java` | Labels for all real event types and an indicator when an alert was sent. |
| `ui/security/ThreatMonitorActivity.java` + layout | New ASC screen showing persistent abuse streaks, active blocks, 7-day event counts and the live notification policy, with links to alert settings and the event log. |
| `ui/security/AdvancedSecurityCenterActivity.java` + layout, manifest | New **Threat & Abuse Monitor** row. |

## Security properties

- Brute-force and probe limits are persistent and shared by the local detector
  and remote login; no in-memory counter can be reset by a restart.
- Auto-blocking still uses `IpBlockStore`; events still use `SecurityEventStore`;
  the alert policy is unchanged. Nothing is weakened.
- Notifications are configurable through the existing switches (auth alerts,
  suspicious alerts) and severity/cap settings; they are also gated by the
  device's global notification setting.
- Events are explainable: the detail states why an alert or block fired, and
  the UI reports whether a notification was sent.

## Tests

New: `AbuseCounterStoreTest` (restart persistence, isolation, clearing, stale
pruning, no secret material in JSON), `AbuseControlTest` (brute force survives
restart, threshold block, explainable event, suspicious probes, loopback exempt),
`SystemNotifierSecurityTest` (alerted/unalerted, category toggle, severity,
global notification switch), `ThreatMonitorActivityTest`. Extended
`AdvancedSecurityCenterActivityTest`.

Verification: `testDebugUnitTest` + `assembleDebug` — **578 tests, 205
host-skipped, 0 failures, 0 errors**; debug APK assembled.
