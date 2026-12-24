package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.system.PowerDiagnosticsStateStore;
import com.yadaventerprise.phoneserver.data.system.PowerSnapshot;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Phase 3: battery/thermal/CPU/memory diagnostics use real values and safe serialization. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class PowerDiagnosticsTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        PowerDiagnosticsStateStore.reset();
    }

    @Test
    public void thermalLabelsCoverEveryDocumentedLevel() {
        assertEquals("Unavailable", PowerDiagnostics.thermalLabel(-1));
        assertEquals("None", PowerDiagnostics.thermalLabel(0));
        assertEquals("Light", PowerDiagnostics.thermalLabel(1));
        assertEquals("Moderate", PowerDiagnostics.thermalLabel(2));
        assertEquals("Severe", PowerDiagnostics.thermalLabel(3));
        assertEquals("Critical", PowerDiagnostics.thermalLabel(4));
        assertEquals("Emergency", PowerDiagnostics.thermalLabel(5));
        assertEquals("Shutdown", PowerDiagnostics.thermalLabel(6));
        assertEquals("Unknown", PowerDiagnostics.thermalLabel(99));
    }

    @Test
    public void unavailableReadingsAreNotInvented() {
        assertEquals("Unavailable", PowerDiagnostics.formatTemperature(Float.NaN));
        assertEquals("Unavailable", PowerDiagnostics.formatBatteryPercent(-1));
        assertEquals("Unavailable", PowerDiagnostics.formatLoad1m(-1f));
        assertEquals("45%", PowerDiagnostics.formatBatteryPercent(45));
        assertTrue(PowerDiagnostics.formatTemperature(33.5f).contains("33.5"));
    }

    @Test
    public void snapshotCapturesRealStateAndPersistsSafely() {
        PowerSnapshot snapshot = PowerDiagnostics.captureAndSave(context);
        assertTrue(snapshot.timestampMillis > 0);
        assertTrue(snapshot.ramTotalBytes >= 0);
        assertTrue(snapshot.cpuPercent >= 0 && snapshot.cpuPercent <= 100);
        assertFalse(snapshot.manufacturer.isEmpty());
        PowerDiagnosticsStateStore.reset();
        PowerSnapshot reloaded = PowerDiagnosticsStateStore.get(context).get();
        assertEquals(snapshot.thermalLabel, reloaded.thermalLabel);
        assertEquals(snapshot.wakeLockEnabled, reloaded.wakeLockEnabled);
        assertEquals(snapshot.wakeLockTimeoutMinutes, reloaded.wakeLockTimeoutMinutes);
    }

    @Test
    public void snapshotJsonSanitizesTextFields() {
        PowerSnapshot s = PowerDiagnostics.snapshot(context);
        s.manufacturer = "Acme pw=secretToken";
        s.thermalLabel = "Authorization: Bearer token123";
        PowerDiagnosticsStateStore.get(context).save(s);
        PowerDiagnosticsStateStore.reset();
        PowerSnapshot loaded = PowerDiagnosticsStateStore.get(context).get();
        assertFalse(loaded.manufacturer.contains("secretToken"));
        assertFalse(loaded.thermalLabel.contains("token123"));
        assertTrue(loaded.thermalLabel.contains("[redacted]"));
    }
}
