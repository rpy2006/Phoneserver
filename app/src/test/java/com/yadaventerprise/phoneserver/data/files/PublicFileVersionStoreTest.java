package com.yadaventerprise.phoneserver.data.files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.network.http.DataException;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/**
 * Public-file version tests. They deliberately avoid the SQLite-backed project
 * store so they also run on hosts where Robolectric's SQLite runtime is absent.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class PublicFileVersionStoreTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private Context context;
    private FileVersionStore store;

    @Before
    public void setUp() throws Exception {
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        deleteRecursively(new File(context.getFilesDir(), "file-management"));
        FileVersionStore.reset();
        store = FileVersionStore.get(context);
    }

    @After
    public void tearDown() {
        FileVersionStore.reset();
        DataTestSupport.resetSystemDatabase();
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteRecursively(child);
        }
        file.delete();
    }

    private File writePublic(String name, String body) throws Exception {
        File file = new File(ContentStore.getPublicFilesDir(context), name);
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) assertTrue(parent.mkdirs());
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(body.getBytes(StandardCharsets.UTF_8));
        }
        return file;
    }

    private static String read(File file) throws Exception {
        return new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private File versionsDir() {
        return new File(context.getFilesDir(), "file-management/versions");
    }

    private int contentFileCount() {
        File[] files = versionsDir().listFiles();
        int count = 0;
        if (files != null) {
            for (File f : files) {
                if (f.isFile() && !f.getName().startsWith(".") && !f.getName().endsWith(".json")) count++;
            }
        }
        return count;
    }

    @Test
    public void publicVersionKeysAreNormalizedAndListedNewestFirst() throws Exception {
        File file = writePublic("docs/note.txt", "one");
        store.snapshotPublicFile(context, file, "/docs/note.txt", "before-upload-overwrite");

        List<FileVersion> versions = store.listPublicVersions("docs/note.txt");
        assertEquals(1, versions.size());
        assertEquals("docs/note.txt", versions.get(0).fileId);
        assertEquals("before-upload-overwrite", versions.get(0).reason);
        assertEquals(3, versions.get(0).sizeBytes);

        // The same file addressed with a backslash or leading slash must match.
        assertEquals(1, store.listPublicVersions("/docs/note.txt").size());
        assertEquals(1, store.listPublicVersions("docs\\note.txt").size());
        assertEquals(0, store.listPublicVersions("docs/other.txt").size());
    }

    @Test
    public void invalidPublicPathsAreRejected() throws Exception {
        File file = writePublic("note.txt", "content");
        DataException empty = assertThrows(DataException.class,
                () -> store.snapshotPublicFile(context, file, "", "test"));
        assertEquals(400, empty.httpStatus());
        DataException traversal = assertThrows(DataException.class,
                () -> store.snapshotPublicFile(context, file, "../escape.txt", "test"));
        assertEquals(400, traversal.httpStatus());
    }

    @Test
    public void versionsArePrunedToTheRetentionLimit() throws Exception {
        int total = FileVersionStore.MAX_VERSIONS_PER_FILE + 5;
        for (int i = 0; i < total; i++) {
            File file = writePublic("pruned.txt", "body " + i);
            store.snapshotPublicFile(context, file, "pruned.txt", "update");
        }
        List<FileVersion> versions = store.listPublicVersions("pruned.txt");
        assertEquals(FileVersionStore.MAX_VERSIONS_PER_FILE, versions.size());
        assertEquals(FileVersionStore.MAX_VERSIONS_PER_FILE, contentFileCount());
        // Newest content is retained, oldest has been pruned.
        assertEquals("body " + (total - 1), read(store.contentFile(versions.get(0).id)));
    }

    @Test
    public void restoreKeepsCurrentContentAsANewVersion() throws Exception {
        File file = writePublic("restore/note.txt", "one");
        FileVersion original = store.snapshotPublicFile(context, file, "restore/note.txt", "update");

        File current = writePublic("restore/note.txt", "two");
        store.restorePublicVersion(context, original.id);

        assertEquals("one", read(current));
        List<FileVersion> versions = store.listPublicVersions("restore/note.txt");
        assertEquals(2, versions.size());
        assertEquals("before-restore", versions.get(0).reason);
        assertEquals(3, versions.get(0).sizeBytes);
        assertEquals(original.id, versions.get(1).id);
    }

    @Test
    public void deleteVersionRemovesMetadataAndContent() throws Exception {
        File file = writePublic("delete.txt", "content");
        FileVersion version = store.snapshotPublicFile(context, file, "delete.txt", "update");
        File content = new File(versionsDir(), version.storageName);
        assertTrue(content.exists());

        store.deleteVersion(version.id);

        assertFalse(content.exists());
        assertEquals(0, store.listPublicVersions("delete.txt").size());
        assertThrows(DataException.class, () -> store.get(version.id));
    }

    @Test
    public void restoreRejectsUnknownVersions() {
        DataException missing = assertThrows(DataException.class,
                () -> store.restorePublicVersion(context, "missing"));
        assertEquals(404, missing.httpStatus());
    }
}
