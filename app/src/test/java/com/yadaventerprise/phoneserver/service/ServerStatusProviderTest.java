package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.system.ControlSurfaceStateStore;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceState;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceStateStore;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Phase 4: tile/widget status comes from real foreground-service state and is sanitized. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ServerStatusProviderTest {

    private Context context;
    private ForegroundServiceStateStore store;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        ForegroundServiceStateStore.reset();
        ControlSurfaceStateStore.reset();
        store = ForegroundServiceStateStore.get(context);
        store.save(new ForegroundServiceState());
    }

    @Test
    public void stoppedStateReportsStartAction() {
        ServerStatusProvider.Snapshot snap = ServerStatusProvider.snapshot(context);
        assertEquals(ForegroundServiceState.STATUS_STOPPED, snap.status);
        assertEquals("PhoneServer off", snap.title);
        assertEquals("Tap to start", snap.detail);
        assertFalse(snap.active);
        assertFalse(snap.stopAction);
    }

    @Test
    public void startingStateReportsStopAction() {
        ForegroundServiceState state = store.get();
        state.status = ForegroundServiceState.STATUS_STARTING;
        store.save(state);
        ServerStatusProvider.Snapshot snap = ServerStatusProvider.snapshot(context);
        assertEquals(ForegroundServiceState.STATUS_STARTING, snap.status);
        assertEquals("PhoneServer starting", snap.title);
        assertTrue(snap.stopAction);
        assertFalse(snap.active);
    }

    @Test
    public void failedStateIsSanitizedAndTruncated() {
        ForegroundServiceState state = store.get();
        state.status = ForegroundServiceState.STATUS_FAILED;
        state.lastStartError = "Authorization: Bearer secretToken pw=myPass "
                + "repeated repeated repeated repeated repeated repeated repeated repeated";
        store.save(state);
        ServerStatusProvider.Snapshot snap = ServerStatusProvider.snapshot(context);
        assertEquals(ForegroundServiceState.STATUS_FAILED, snap.status);
        assertEquals("Needs attention", snap.title);
        assertFalse(snap.stopAction);
        assertFalse(snap.detail.contains("secretToken"));
        assertFalse(snap.detail.contains("myPass"));
        assertTrue(snap.detail.contains("[redacted]"));
        assertTrue(snap.detail.length() <= ServerStatusProvider.MAX_DETAIL_LENGTH);
    }

    @Test
    public void truncateLimitsLengthAndFlattensNewlines() {
        assertEquals("a b", ServerStatusProvider.truncate("a\nb\r"));
        String longText = "x".repeat(200);
        String truncated = ServerStatusProvider.truncate(longText);
        assertEquals(ServerStatusProvider.MAX_DETAIL_LENGTH, truncated.length());
        assertTrue(truncated.endsWith("\u2026"));
    }
}
