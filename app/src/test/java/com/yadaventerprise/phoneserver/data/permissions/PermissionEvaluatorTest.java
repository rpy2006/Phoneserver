package com.yadaventerprise.phoneserver.data.permissions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.permissions.PermissionItem.Requirement;
import org.junit.Test;

/** Pure-JVM verification of all seven permission states and version rules. */
public class PermissionEvaluatorTest {

    @Test
    public void coversEveryRequiredState() {
        PermissionItem notifications = PermissionInventory.findForSdk(
                PermissionInventory.ID_NOTIFICATIONS, 34);
        PermissionItem camera = PermissionInventory.findForSdk(PermissionInventory.ID_CAMERA, 34);
        PermissionItem battery = PermissionInventory.findForSdk(PermissionInventory.ID_BATTERY, 34);
        PermissionItem allFiles = PermissionInventory.findForSdk(PermissionInventory.ID_ALL_FILES, 34);
        PermissionItem core = PermissionInventory.findForSdk("core_network", 34);

        assertEquals(PermissionState.GRANTED,
                PermissionEvaluator.resolve(notifications, 34, true, false, false, false));
        assertEquals(PermissionState.NOT_GRANTED,
                PermissionEvaluator.resolve(notifications, 34, false, false, false, false));
        assertEquals(PermissionState.DENIED,
                PermissionEvaluator.resolve(notifications, 34, false, true, true, false));
        assertEquals(PermissionState.PERMANENTLY_DENIED,
                PermissionEvaluator.resolve(notifications, 34, false, true, false, false));
        assertEquals(PermissionState.RESTRICTED_BY_ANDROID,
                PermissionEvaluator.resolve(battery, 34, false, true, false, false));
        assertEquals(PermissionState.OPTIONAL,
                PermissionEvaluator.resolve(camera, 34, false, false, false, false));
        assertEquals(PermissionState.OPTIONAL,
                PermissionEvaluator.resolve(allFiles, 34, false, false, false, false));
        assertEquals(PermissionState.OPTIONAL,
                PermissionEvaluator.resolve(battery, 34, false, false, false, false));
        assertEquals(PermissionState.NOT_APPLICABLE,
                PermissionEvaluator.resolve(notifications, 32, false, false, false, false));
        assertEquals(PermissionState.GRANTED, PermissionEvaluator.installTimeState());
        assertEquals(PermissionState.GRANTED,
                PermissionEvaluator.resolve(core, 34, false, false, false, false));
    }

    @Test
    public void deniedRequiredPermissionExplainsAffectedFeature() {
        PermissionItem notifications = PermissionInventory.findForSdk(
                PermissionInventory.ID_NOTIFICATIONS, 34);
        PermissionState state = PermissionEvaluator.resolve(notifications, 34, false, true, false, false);
        assertTrue(state.requiresSettingsAction());
        assertTrue(PermissionEvaluator.isEssentialAndUnavailable(notifications, state));
        String explanation = PermissionEvaluator.explanation(notifications, state);
        assertTrue(explanation.contains("Don't ask again"));
        assertTrue(explanation.contains("Task Manager"));
        assertFalse(PermissionEvaluator.isEssentialAndUnavailable(notifications, PermissionState.GRANTED));
    }

    @Test
    public void optionalDenialsNeverBlockTheApp() {
        PermissionItem camera = PermissionInventory.findForSdk(PermissionInventory.ID_CAMERA, 34);
        assertEquals(Requirement.OPTIONAL, camera.requirement());
        assertFalse(PermissionEvaluator.isEssentialAndUnavailable(camera, PermissionState.DENIED));
        assertFalse(PermissionEvaluator.isEssentialAndUnavailable(camera, PermissionState.PERMANENTLY_DENIED));
        assertTrue(PermissionEvaluator.explanation(camera, PermissionState.OPTIONAL)
                .contains("Optional"));
        assertTrue(PermissionEvaluator.explanation(camera, PermissionState.DENIED)
                .contains("Manual pairing"));
    }

    @Test
    public void everyStateHasAlabelAndColor() {
        for (PermissionState state : PermissionState.values()) {
            assertFalse(state.label().isEmpty());
            assertTrue(state.colorRes() != 0);
            assertFalse(PermissionEvaluator.explanation(
                    PermissionInventory.findForSdk(PermissionInventory.ID_CAMERA, 34), state).isEmpty());
        }
    }
}
