package com.yadaventerprise.phoneserver.data.system;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Phase 1: foreground-service diagnostics persist safely without secrets. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ForegroundServiceStateStoreTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        ForegroundServiceStateStore.reset();
    }

    @Test
    public void savesAndReloadsStateWithRedactedErrors() {
        ForegroundServiceStateStore store = ForegroundServiceStateStore.get(context);
        ForegroundServiceState state = new ForegroundServiceState();
        state.status = ForegroundServiceState.STATUS_FAILED;
        state.consecutiveStartFailures = 2;
        state.bootBlockedCount = 1;
        state.lastSuccessfulStartMillis = 1_700_000_000_000L;
        state.lastStartError = "Authorization: Bearer secretToken password=myPass";
        store.save(state);

        // Simulate an app restart so the encrypted file on disk is read again.
        ForegroundServiceStateStore.reset();
        ForegroundServiceState reloaded = ForegroundServiceStateStore.get(context).get();
        assertEquals(ForegroundServiceState.STATUS_FAILED, reloaded.status);
        assertEquals(2, reloaded.consecutiveStartFailures);
        assertEquals(1, reloaded.bootBlockedCount);
        assertEquals(1_700_000_000_000L, reloaded.lastSuccessfulStartMillis);
        assertFalse(reloaded.lastStartError.contains("secretToken"));
        assertFalse(reloaded.lastStartError.contains("myPass"));
        assertTrue(reloaded.lastStartError.contains("[redacted]"));
    }

    @Test
    public void rejectsUnknownStatusValues() {
        ForegroundServiceState state = new ForegroundServiceState();
        state.status = "unexpected";
        ForegroundServiceStateStore.get(context).save(state);
        assertEquals(ForegroundServiceState.STATUS_STOPPED,
                ForegroundServiceStateStore.get(context).get().status);
    }
}
