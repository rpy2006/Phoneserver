package com.yadaventerprise.phoneserver.data.permissions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import org.junit.Test;

/** Pure-JVM verification of sequential, one-at-a-time permission configuration. */
public class PermissionWorkflowTest {

    @Test
    public void firstLaunchSkipsEveryOptionalStep() {
        List<PermissionItem> steps = PermissionWorkflow.stepsFor(34, null, false);
        assertEquals(1, steps.size());
        assertEquals(PermissionInventory.ID_NOTIFICATIONS, steps.get(0).id());
        assertEquals(PermissionItem.Requirement.REQUIRED, steps.get(0).requirement());
    }

    @Test
    public void olderAndroidNeedsNoRuntimePromptOnFirstLaunch() {
        assertTrue(PermissionWorkflow.stepsFor(24, null, false).isEmpty());
        assertTrue(PermissionWorkflow.stepsFor(32, null, false).isEmpty());
    }

    @Test
    public void settingsReviewIncludesAllConfigurableStepsForSdk() {
        List<PermissionItem> steps = PermissionWorkflow.stepsFor(34, null, true);
        assertEquals(ids(PermissionInventory.configurableItems(34)), ids(steps));
        assertTrue(ids(steps).contains(PermissionInventory.ID_BATTERY));
        assertTrue(ids(steps).contains(PermissionInventory.ID_ALL_FILES));
        assertTrue(ids(steps).contains(PermissionInventory.ID_CAMERA));
        assertFalse(ids(steps).contains(PermissionInventory.ID_LEGACY_STORAGE));
    }

    private static List<String> ids(List<PermissionItem> items) {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        for (PermissionItem item : items) out.add(item.id());
        return out;
    }

    @Test
    public void explicitOptionalTargetIsVisitedFirst() {
        List<PermissionItem> steps = PermissionWorkflow.stepsFor(34, PermissionInventory.ID_CAMERA, false);
        assertEquals(PermissionInventory.ID_CAMERA, steps.get(0).id());
        assertEquals(PermissionInventory.ID_NOTIFICATIONS, steps.get(1).id());
    }

    @Test
    public void workflowVisitsStepsSequentiallyAndRecordsOutcomes() {
        PermissionWorkflow workflow = PermissionWorkflow.create(34, null, true);
        int total = workflow.total();
        assertEquals(0, workflow.position());
        assertFalse(workflow.isComplete());
        assertTrue(workflow.progressLabel().startsWith("Step 1 of "));
        int visited = 0;
        while (!workflow.isComplete()) {
            PermissionItem current = workflow.current();
            assertEquals(workflow.position(), visited);
            assertTrue(current.isConfigurable());
            workflow.record(PermissionState.DENIED);
            visited++;
        }
        assertEquals(total, visited);
        assertEquals(total, workflow.outcomes().size());
        assertNull(workflow.current());
        assertEquals("Setup complete", workflow.progressLabel());
        assertTrue(workflow.hasEssentialDenial()); // notifications denied
    }

    @Test
    public void grantingRequiredPermissionClearsEssentialDenial() {
        PermissionWorkflow workflow = PermissionWorkflow.create(34, null, false);
        workflow.record(PermissionState.GRANTED);
        assertTrue(workflow.isComplete());
        assertFalse(workflow.hasEssentialDenial());
    }
}
