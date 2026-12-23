package com.yadaventerprise.phoneserver.data.modules.notes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.modules.ModuleSecretBox;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class NotesModuleTest {

    @Before
    public void setUp() throws Exception {
        ModuleSecretBox.reset();
        NotesStore.reset();
        NotesStore store = NotesStore.get(RuntimeEnvironment.getApplication());
        store.saveConfig(new NotesConfig());
        store.clear();
        store.clearHistory();
    }

    @Test
    public void noteBodyIsEncryptedAtRestAndRoundTrips() throws Exception {
        NotesStore store = NotesStore.get(RuntimeEnvironment.getApplication());
        NoteEntry note = NotesService.create(RuntimeEnvironment.getApplication(), "",
                "My title", "secret body", "work,personal", false);
        NoteEntry loaded = store.find(note.id);
        assertNotNull(loaded);
        assertEquals("secret body", loaded.plainBody());
        assertTrue(ModuleSecretBox.isEncrypted(loaded.encryptedBody));
        assertFalse(loaded.toStoredJson().toString().contains("secret body"));
        assertEquals("secret body", loaded.toPublicJson().optString("body"));
    }

    @Test
    public void updateCreatesRevisionAndSupportsRestore() throws Exception {
        NotesStore store = NotesStore.get(RuntimeEnvironment.getApplication());
        NoteEntry note = NotesService.create(RuntimeEnvironment.getApplication(), "",
                "Title", "v1", "tag", false);
        NoteEntry updated = NotesService.update(RuntimeEnvironment.getApplication(), note,
                Integer.valueOf(note.revision), "Title 2", "v2", "tag2", null);
        assertEquals(2, updated.revision);
        List<NoteRevision> history = store.revisions();
        assertEquals(1, history.size());
        assertEquals("v1", ModuleSecretBox.decrypt(history.get(0).encryptedBody));
        NoteEntry restored = NotesService.restore(RuntimeEnvironment.getApplication(), updated, history.get(0));
        assertEquals(3, restored.revision);
        assertEquals("v1", restored.plainBody());
    }

    @Test
    public void searchFindsTitleTagAndBodyAndSanitizesInput() throws Exception {
        NotesService.create(RuntimeEnvironment.getApplication(), "", "Shopping", "buy milk", "home", false);
        NotesService.create(RuntimeEnvironment.getApplication(), "", "Work", "deploy server", "ops", false);
        List<NoteEntry> all = NotesStore.get(RuntimeEnvironment.getApplication()).notes();
        assertEquals(1, NotesService.search(all, "milk").size());
        assertEquals(1, NotesService.search(all, "ops").size());
        assertEquals(1, NotesService.search(all, "Shopping").size());
        assertEquals("abc", NotesPolicy.normalizeTitle("<b>abc</b>"));
        assertEquals("a,b", NotesPolicy.normalizeTags("A, b, a, <x>"));
    }

    @Test
    public void revisionConflictIsRejected() throws Exception {
        NoteEntry note = NotesService.create(RuntimeEnvironment.getApplication(), "",
                "T", "body", "", false);
        try {
            NotesService.update(RuntimeEnvironment.getApplication(), note, Integer.valueOf(99),
                    "T2", "body2", null, null);
            org.junit.Assert.fail("expected conflict");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().contains("conflict"));
        }
    }
}
