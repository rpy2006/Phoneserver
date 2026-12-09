package com.yadaventerprise.phoneserver.data.maintenance;

import static org.junit.Assert.*;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.sharing.ShareLink;
import com.yadaventerprise.phoneserver.data.sharing.ShareStore;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.util.List;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class MaintenanceRunnerTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private Context context;

    @Before public void setUp() {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        MaintenanceTaskStore.reset();
        MaintenanceHistoryStore.reset();
    }

    @Test public void defaultsAreSeededAndRunnable() {
        List<MaintenanceTask> tasks = MaintenanceTaskStore.get(context).all();
        assertTrue(tasks.size() >= 7);
        MaintenanceTask storage = null;
        for (MaintenanceTask t : tasks) if (MaintenanceTask.TYPE_CHECK_STORAGE.equals(t.type)) storage = t;
        assertNotNull(storage);
        com.yadaventerprise.phoneserver.data.system.MaintenanceReport report = MaintenanceRunner.runNow(context, storage.id);
        assertTrue(report.success);
        MaintenanceTask after = MaintenanceTaskStore.get(context).get(storage.id);
        assertEquals("success", after.lastStatus);
        assertTrue(after.lastRunAt > 0);
        List<MaintenanceHistoryStore.Entry> history = MaintenanceHistoryStore.get(context).list(storage.id, 10);
        assertFalse(history.isEmpty());
        assertTrue(history.get(0).success);
    }

    @Test public void expiredSharingLinksAreRemoved() throws Exception {
        ShareStore store = ShareStore.get(context);
        long now = System.currentTimeMillis();
        ShareLink expired = new ShareLink();
        expired.name = "old"; expired.rootPath = "docs/a.txt"; expired.type = "file"; expired.permission = "download"; expired.expiresAt = now - 1000;
        store.create(expired, "pw");
        ShareLink keep = new ShareLink();
        keep.name = "keep"; keep.rootPath = "docs/b.txt"; keep.type = "file"; keep.permission = "download"; keep.expiresAt = now + 60_000;
        store.create(keep, null);
        assertEquals(2, store.all().size());

        MaintenanceTask task = null;
        for (MaintenanceTask t : MaintenanceTaskStore.get(context).all()) {
            if (MaintenanceTask.TYPE_REMOVE_EXPIRED_SHARES.equals(t.type)) task = t;
        }
        assertNotNull(task);
        com.yadaventerprise.phoneserver.data.system.MaintenanceReport report = MaintenanceRunner.runNow(context, task.id);
        assertTrue(report.success);
        assertEquals(1, report.expiredShareLinksRemoved);
        assertEquals(1, ShareStore.get(context).all().size());
        assertEquals("keep", ShareStore.get(context).all().get(0).name);
    }
}
