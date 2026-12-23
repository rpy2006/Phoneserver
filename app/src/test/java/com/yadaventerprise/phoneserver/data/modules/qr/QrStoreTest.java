package com.yadaventerprise.phoneserver.data.modules.qr;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.file.Files;
import org.junit.Before;
import org.junit.Test;

public class QrStoreTest {

    private QrStore store;

    @Before
    public void setUp() throws Exception {
        File dir = Files.createTempDirectory("qr-store").toFile();
        store = QrStore.forDir(dir);
    }

    @Test
    public void saveAndFind_encryptsContentAtRest() throws Exception {
        QrEntry entry = QrEntry.create("id-1", "My QR", "https://example.com", 700, 2, 1000L);
        assertTrue(entry.encryptedContent.startsWith("v1:") || entry.encryptedContent.startsWith("ks2:"));
        assertNotEquals("https://example.com", entry.encryptedContent);
        assertTrue(store.save(entry, 100));

        QrEntry found = store.find("id-1");
        assertNotNull(found);
        assertEquals("My QR", found.name);
        assertEquals("https://example.com", found.plainContent());
    }

    @Test
    public void deleteRemovesEntry() throws Exception {
        store.save(QrEntry.create("id-2", "n", "content", 700, 2, 1L), 100);
        assertTrue(store.delete("id-2"));
        assertNull(store.find("id-2"));
    }
}
