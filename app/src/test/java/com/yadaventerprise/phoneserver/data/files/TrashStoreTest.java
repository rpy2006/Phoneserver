package com.yadaventerprise.phoneserver.data.files;

import static org.junit.Assert.*;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.Records;
import com.yadaventerprise.phoneserver.data.storage.FileStore;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.io.File;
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
public class TrashStoreTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private Context context;
    private String projectId;

    @Before
    public void setUp() throws Exception {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        TrashStore.reset();
        projectId = ProjectStore.create(context, "Alpha", "", 0, 0).id;
    }

    @Test
    public void projectFileMovesToTrashAndRestoresWithoutOverwrite() throws Exception {
        Records.FileRecord rec = FileStore.upload(context, projectId, "", "note.txt", "text/plain",
                DataTestSupport.bytes("hello"), 5, "", "");
        File original = FileStore.contentFile(context, rec);
        assertTrue(original.exists());

        TrashEntry entry = TrashStore.get(context).moveProjectFileToTrash(context, projectId, rec.id);
        assertFalse(original.exists());
        assertEquals(1, TrashStore.get(context).list().size());
        assertThrows(Exception.class, () -> FileStore.require(context, projectId, rec.id));

        // create a conflicting file with same name
        FileStore.upload(context, projectId, "", "note.txt", "text/plain", DataTestSupport.bytes("newer"), 5, "", "");

        TrashStore.get(context).restore(context, entry.id);
        assertEquals(0, TrashStore.get(context).list().size());
        boolean foundRestored = false;
        for (Records.FileRecord f : FileStore.listAll(context, projectId)) {
            if (f.originalName.startsWith("note") && f.originalName.contains("restored")) foundRestored = true;
        }
        assertTrue("restored file should get non-conflicting name", foundRestored);
    }
}
