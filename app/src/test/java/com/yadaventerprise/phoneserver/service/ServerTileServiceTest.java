package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Intent;
import com.yadaventerprise.phoneserver.data.system.ControlSurfaceState;
import com.yadaventerprise.phoneserver.data.system.ControlSurfaceStateStore;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceState;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceStateStore;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Phase 4: Quick Settings tile routes Start/Stop through the safe foreground-start helper. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ServerTileServiceTest {

    private Application app;

    @Before
    public void setUp() {
        app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).clearStartedServices();
        ForegroundServiceStateStore.reset();
        ControlSurfaceStateStore.reset();
        ForegroundServiceStateStore.get(app).save(new ForegroundServiceState());
        ServerTileService.requestRefresh(app);
    }

    @Test
    public void clickWhenStoppedStartsForegroundServiceAsUserInitiated() {
        ServerTileService service = Robolectric.buildService(ServerTileService.class).create().get();
        service.onClick();

        Intent started = Shadows.shadowOf(app).getNextStartedService();
        assertNotNull(started);
        assertEquals(ServerService.class.getName(), started.getComponent().getClassName());
        assertEquals(ServerService.ACTION_START, started.getAction());
        assertTrue(started.getBooleanExtra(ForegroundStartHelper.EXTRA_USER_INITIATED, false));

        ControlSurfaceState state = ControlSurfaceStateStore.get(app).get();
        assertEquals(1, state.tileClickCount);
        assertEquals("start", state.lastTileAction);
        assertTrue(state.lastTileClickMillis > 0);
    }

    @Test
    public void clickWhenStartingStopsServer() {
        ForegroundServiceState state = ForegroundServiceStateStore.get(app).get();
        state.status = ForegroundServiceState.STATUS_STARTING;
        ForegroundServiceStateStore.get(app).save(state);

        ServerTileService service = Robolectric.buildService(ServerTileService.class).create().get();
        service.onClick();

        Intent started = Shadows.shadowOf(app).getNextStartedService();
        assertNotNull(started);
        assertEquals(ServerService.ACTION_STOP, started.getAction());
        assertEquals("stop", ControlSurfaceStateStore.get(app).get().lastTileAction);
    }

    @Test
    public void blockedReasonIsSanitizedInDiagnostics() {
        ControlSurfaceState state = ControlSurfaceStateStore.get(app).get();
        state.lastBlockedReason = "Bearer secretToken pw=myPass";
        ControlSurfaceStateStore.get(app).save(state);
        ControlSurfaceStateStore.reset();
        ControlSurfaceState reloaded = ControlSurfaceStateStore.get(app).get();
        assertTrue(reloaded.lastBlockedReason.contains("[redacted]"));
        assertTrue(!reloaded.lastBlockedReason.contains("secretToken"));
    }
}
