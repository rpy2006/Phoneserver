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

    @Test
    public void projectFolderMovesEveryFileAndSubfolderToTrash() throws Exception {
        FileStore.ensureFolder(context, projectId, "docs");
        FileStore.ensureFolder(context, projectId, "docs/2024");
        Records.FileRecord a = FileStore.upload(context, projectId, "docs", "a.txt", "text/plain",
                DataTestSupport.bytes("alpha"), 5, "", "");
        Records.FileRecord b = FileStore.upload(context, projectId, "docs/2024", "b.txt", "text/plain",
                DataTestSupport.bytes("bravo"), 5, "", "");
        Records.FileRecord keep = FileStore.upload(context, projectId, "", "keep.txt", "text/plain",
                DataTestSupport.bytes("keep"), 4, "", "");
        File aContent = FileStore.contentFile(context, a);
        File bContent = FileStore.contentFile(context, b);
        assertTrue(aContent.exists());
        assertTrue(bContent.exists());

        TrashStore.FolderMoveResult result =
                TrashStore.get(context).moveProjectFolderToTrash(context, projectId, "docs");
        assertEquals(2, result.filesMoved);
        assertEquals(2, result.foldersDeleted);
        assertEquals(10, result.bytesMoved);
        assertFalse("folder content should leave the project", aContent.exists());
        assertFalse("nested folder content should leave the project", bContent.exists());
        assertEquals(2, TrashStore.get(context).list().size());
        assertEquals(1, FileStore.listAll(context, projectId).size());
        assertEquals(keep.id, FileStore.listAll(context, projectId).get(0).id);
        assertEquals(0, FileStore.listFolders(context, projectId).size());

        for (TrashEntry entry : new java.util.ArrayList<>(TrashStore.get(context).list())) {
            TrashStore.get(context).restore(context, entry.id);
        }
        assertEquals(0, TrashStore.get(context).list().size());
        assertEquals(3, FileStore.listAll(context, projectId).size());
        assertEquals(2, FileStore.listFolders(context, projectId).size());
        boolean restoredNested = false;
        for (Records.FileRecord f : FileStore.listAll(context, projectId)) {
            if ("docs/2024".equals(f.folderPath) && "b.txt".equals(f.originalName)) restoredNested = true;
        }
        assertTrue("nested restore must recreate its original folder", restoredNested);
    }

    @Test
    public void projectFolderTrashRejectsMissingFolderAndHandlesEmptyFolder() throws Exception {
        FileStore.ensureFolder(context, projectId, "empty");
        com.yadaventerprise.phoneserver.network.http.DataException missing = assertThrows(
                com.yadaventerprise.phoneserver.network.http.DataException.class,
                () -> TrashStore.get(context).moveProjectFolderToTrash(context, projectId, "nope"));
        assertEquals(404, missing.httpStatus());
        TrashStore.FolderMoveResult empty =
                TrashStore.get(context).moveProjectFolderToTrash(context, projectId, "empty");
        assertEquals(0, empty.filesMoved);
        assertEquals(1, empty.foldersDeleted);
        assertEquals(0, FileStore.listFolders(context, projectId).size());
    }
}
