package com.yadaventerprise.phoneserver.data.modules.dbbrowser;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.file.Files;
import org.junit.Before;
import org.junit.Test;

public class DbBrowserStoreTest {

    private DbBrowserStore store;

    @Before
    public void setUp() throws Exception {
        File dir = Files.createTempDirectory("dbbrowser-store").toFile();
        store = DbBrowserStore.forDir(dir);
    }

    @Test
    public void saveAndListSavedQueries() throws Exception {
        SavedQuery q = SavedQuery.create("proj1", "main", "List users", "SELECT * FROM users", true, 100L);
        assertTrue(store.save(q));
        SavedQuery found = store.find(q.id);
        assertNotNull(found);
        assertEquals("proj1", found.projectId);
        assertEquals("SELECT * FROM users", found.sql);
        assertTrue(found.readOnly);
    }

    @Test
    public void deleteRemovesQuery() throws Exception {
        SavedQuery q = SavedQuery.create("proj1", "main", "Q", "SELECT 1", true, 1L);
        store.save(q);
        assertTrue(store.delete(q.id));
        assertNull(store.find(q.id));
    }
}
