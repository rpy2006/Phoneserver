package com.yadaventerprise.phoneserver.data.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Regression tests for unique temporary files and safe, atomic replacement. */
public class AtomicFileTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void tempFileIsUniqueAndNeverTruncatesAnExistingSibling() throws Exception {
        File target = new File(tmp.getRoot(), "backup.zip");
        File first = AtomicFile.tempFile(target, "create");
        Files.write(first.toPath(), "stale".getBytes(StandardCharsets.UTF_8));

        File second = AtomicFile.tempFile(target, "create");

        assertNotEquals(first.getAbsolutePath(), second.getAbsolutePath());
        assertEquals("stale", new String(Files.readAllBytes(first.toPath()), StandardCharsets.UTF_8));
        assertFalse(second.exists());
        assertEquals(tmp.getRoot().getCanonicalPath(), first.getParentFile().getCanonicalPath());
        assertTrue(first.getName().contains(".tmp"));
    }

    @Test
    public void publishReplacesTargetAndLeavesNoTempSibling() throws Exception {
        File target = new File(tmp.getRoot(), "backup.zip");
        Files.write(target.toPath(), "old".getBytes(StandardCharsets.UTF_8));

        File write = AtomicFile.tempFile(target, "create");
        try (FileOutputStream out = new FileOutputStream(write)) {
            out.write("new".getBytes(StandardCharsets.UTF_8));
        }
        AtomicFile.publish(write, target);

        assertEquals("new", new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8));
        assertFalse(write.exists());
        for (File child : tmp.getRoot().listFiles()) {
            assertFalse("no temp sibling should remain: " + child.getName(),
                    child.getName().contains(".tmp"));
        }
    }

    @Test
    public void publishFailsSafelyWhenTempIsMissing() throws Exception {
        File target = new File(tmp.getRoot(), "backup.zip");
        Files.write(target.toPath(), "keep".getBytes(StandardCharsets.UTF_8));

        assertThrows(java.io.IOException.class,
                () -> AtomicFile.publish(new File(tmp.getRoot(), "missing.tmp"), target));

        assertEquals("keep", new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8));
    }

    @Test
    public void cleanupRemovesOnlyTempArtifacts() throws Exception {
        File target = new File(tmp.getRoot(), "backup.zip");
        Files.write(target.toPath(), "real".getBytes(StandardCharsets.UTF_8));
        File stale = new File(tmp.getRoot(),
                "backup.zip.create-00000000000000000000000000000000.tmp");
        Files.write(stale.toPath(), "junk".getBytes(StandardCharsets.UTF_8));
        File unrelated = new File(tmp.getRoot(), "other.zip");
        Files.write(unrelated.toPath(), "keep".getBytes(StandardCharsets.UTF_8));
        File userTemp = new File(tmp.getRoot(), "notes.tmp");
        Files.write(userTemp.toPath(), "keep".getBytes(StandardCharsets.UTF_8));
        assertTrue(tmp.newFolder("dir.with.tmp").isDirectory());

        AtomicFile.cleanupTempArtifacts(tmp.getRoot());

        assertFalse(stale.exists());
        assertTrue(target.exists());
        assertTrue(unrelated.exists());
        assertTrue(userTemp.exists());
        assertTrue(new File(tmp.getRoot(), "dir.with.tmp").isDirectory());
    }
}
