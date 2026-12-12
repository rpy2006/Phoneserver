package com.yadaventerprise.phoneserver.data.files;

import static org.junit.Assert.*;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.Records;
import com.yadaventerprise.phoneserver.data.storage.FileStore;
import com.yadaventerprise.phoneserver.data.storage.ProjectStore;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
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
public class FileVersionStoreTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private Context context;
    private String projectId;

    @Before
    public void setUp() throws Exception {
        DataTestSupport.assumeRobolectricRuntimeSupported();
        context = RuntimeEnvironment.getApplication();
        DataTestSupport.freshDataRoot(context, tmp.getRoot());
        FileVersionStore.reset();
        projectId = ProjectStore.create(context, "Alpha", "", 0, 0).id;
    }

    @Test
    public void overwriteCreatesVersionAndRestoreBringsBackOldContent() throws Exception {
        Records.FileRecord v1 = FileStore.upload(context, projectId, "", "note.txt", "text/plain",
                DataTestSupport.bytes("v1"), 2, "", "");
        FileStore.uploadInternal(context, projectId, "", "note.txt", "text/plain",
                DataTestSupport.bytes("v2-content"), 10, "", "", true);

        java.util.List<FileVersion> versions = FileVersionStore.get(context).listProjectVersions(projectId, v1.id);
        assertEquals(1, versions.size());

        FileVersionStore.get(context).restoreProjectVersion(context, versions.get(0).id);
        Records.FileRecord current = FileStore.require(context, projectId, v1.id);
        java.io.File content = FileStore.contentFile(context, current);
        String text = new String(java.nio.file.Files.readAllBytes(content.toPath()), java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("v1", text);
    }
}
