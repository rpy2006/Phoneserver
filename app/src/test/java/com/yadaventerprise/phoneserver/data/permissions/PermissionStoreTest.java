package com.yadaventerprise.phoneserver.data.permissions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;

/** Onboarding persistence and revocation snapshot behaviour. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class PermissionStoreTest {

    private Context context;

    @Before
    public void setUp() {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        context = RuntimeEnvironment.getApplication();
        PermissionStore.reset(context);
    }

    @Test
    public void firstLaunchPopupIsShownOnlyOnce() {
        assertFalse(PermissionStore.isOnboardingSeen(context));
        assertFalse(PermissionStore.isOnboardingCompleted(context));
        PermissionStore.markOnboardingSeen(context);
        assertTrue(PermissionStore.isOnboardingSeen(context));
        assertFalse(PermissionStore.isOnboardingCompleted(context));
        PermissionStore.markOnboardingCompleted(context);
        assertTrue(PermissionStore.isOnboardingSeen(context));
        assertTrue(PermissionStore.isOnboardingCompleted(context));
    }

    @Test
    public void requestedFlagsAndLastCheckedArePersisted() {
        assertFalse(PermissionStore.wasRequested(context, PermissionInventory.ID_NOTIFICATIONS));
        PermissionStore.markRequested(context, PermissionInventory.ID_NOTIFICATIONS);
        assertTrue(PermissionStore.wasRequested(context, PermissionInventory.ID_NOTIFICATIONS));
        assertEquals(0L, PermissionStore.lastCheckedMillis(context));
        PermissionStore.saveLastChecked(context, 123456L);
        assertEquals(123456L, PermissionStore.lastCheckedMillis(context));
    }

    @Test
    public void revocationSnapshotTracksNewlyRevokedPermissions() {
        Set<String> granted = new HashSet<>(Collections.singleton(PermissionInventory.ID_NOTIFICATIONS));
        PermissionStore.saveGrantedSnapshot(context, granted);
        assertEquals(granted, PermissionStore.grantedSnapshot(context));
        PermissionStore.savePendingRevocation(context,
                Collections.singleton(PermissionInventory.ID_NOTIFICATIONS));
        assertEquals(granted, PermissionStore.pendingRevocation(context));
        PermissionStore.clearPendingRevocation(context);
        assertTrue(PermissionStore.pendingRevocation(context).isEmpty());
    }
}
