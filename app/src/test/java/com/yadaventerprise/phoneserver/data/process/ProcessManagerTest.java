package com.yadaventerprise.phoneserver.data.process;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class ProcessManagerTest {

    @Test
    public void filterTasksMatchesQueryAndStatus() {
        List<ManagedTask> tasks = new ArrayList<ManagedTask>();
        tasks.add(task("Backup now", "backup", ManagedTask.STATUS_QUEUED, ""));
        tasks.add(task("Webhook sync", "webhook", ManagedTask.STATUS_FAILED, "timeout"));
        tasks.add(task("Cleanup", "backup", ManagedTask.STATUS_COMPLETED, ""));

        List<ManagedTask> failed = ProcessManager.filterTasks(tasks, "", ManagedTask.STATUS_FAILED);
        assertEquals(1, failed.size());
        assertEquals("Webhook sync", failed.get(0).name);

        List<ManagedTask> query = ProcessManager.filterTasks(tasks, "backup", "all");
        assertEquals(2, query.size());

        List<ManagedTask> queryAndStatus = ProcessManager.filterTasks(tasks, "timeout", "failed");
        assertEquals(1, queryAndStatus.size());
        assertTrue(queryAndStatus.get(0).lastError.contains("timeout"));
    }

    private static ManagedTask task(String name, String action, String status, String error) {
        ManagedTask task = new ManagedTask();
        task.name = name;
        task.action = action;
        task.status = status;
        task.lastError = error;
        return task;
    }
}
