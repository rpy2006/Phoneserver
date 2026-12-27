package com.yadaventerprise.phoneserver.data.hosting;

import static org.junit.Assert.*;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class RepositoryValidatorTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void extractsGitHubStyleArchiveSafely() throws Exception {
        File zip = writeZip("repo-main-abcdef1234567890/", new byte[0],
                "repo-main-abcdef1234567890/index.html", "<h1>Hello</h1>".getBytes(StandardCharsets.UTF_8),
                "repo-main-abcdef1234567890/assets/style.css", "body{}".getBytes(StandardCharsets.UTF_8),
                "repo-main-abcdef1234567890/.env", "SECRET=do-not-copy".getBytes(StandardCharsets.UTF_8),
                "repo-main-abcdef1234567890/.git/config", "git".getBytes(StandardCharsets.UTF_8));
        File dest = tmp.newFolder("extract");
        File root = RepositoryValidator.extract(zip, dest, null, null);
        assertEquals("repo-main-abcdef1234567890", root.getName());
        assertTrue(new File(root, "index.html").isFile());
        assertTrue(new File(root, "assets/style.css").isFile());
        assertFalse(new File(root, ".env").exists());
        assertFalse(new File(root, ".git").exists());
    }

    @Test
    public void rejectsPathTraversalAndAbsoluteEntries() throws Exception {
        String[] malicious = {
            "../escape.txt",
            "safe/../../escape.txt",
            "/etc/passwd",
            "C:/windows/system32.dll",
            "..\\windows\\system32.dll",
            "a/\0/b.txt"
        };
        for (String name : malicious) {
            try {
                RepositoryValidator.validateEntryName(name);
                fail("should reject: " + name);
            } catch (RepositoryValidator.ValidationException expected) {
                assertTrue(expected.getMessage().length() > 0);
            }
        }
    }

    @Test
    public void rejectsArchiveWithTraversalEntry() throws Exception {
        File zip = writeZip(
                "index.html", "<h1>Hi</h1>".getBytes(StandardCharsets.UTF_8),
                "../outside.txt", "pwned".getBytes(StandardCharsets.UTF_8));
        File dest = tmp.newFolder("traversal");
        try {
            RepositoryValidator.extract(zip, dest, null, null);
            fail("traversal archive must be rejected");
        } catch (RepositoryValidator.ValidationException expected) {
            assertFalse(new File(dest.getParentFile(), "outside.txt").exists());
        }
    }

    @Test
    public void rejectsOversizedDirectoryNesting() throws Exception {
        StringBuilder deep = new StringBuilder();
        for (int i = 0; i < 15; i++) deep.append("d").append(i).append('/');
        deep.append("index.html");
        try {
            RepositoryValidator.validateEntryName(deep.toString());
            fail("deep nesting must be rejected");
        } catch (RepositoryValidator.ValidationException expected) {
            assertTrue(expected.getMessage().toLowerCase().contains("deep"));
        }
    }

    @Test
    public void honorsCancellationDuringExtraction() throws Exception {
        File zip = writeZip("index.html", "<h1>Hi</h1>".getBytes(StandardCharsets.UTF_8),
                "a.js", "console.log(1);".getBytes(StandardCharsets.UTF_8));
        File dest = tmp.newFolder("cancelled");
        try {
            RepositoryValidator.extract(zip, dest, null, () -> true);
            fail("cancellation must abort extraction");
        } catch (RepositoryDownloader.CancelledException expected) {
            assertTrue(true);
        }
    }

    private File writeZip(Object... entries) throws Exception {
        File file = tmp.newFile("archive-" + System.nanoTime() + ".zip");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(file))) {
            for (int i = 0; i < entries.length; i += 2) {
                String name = (String) entries[i];
                byte[] content = (byte[]) entries[i + 1];
                ZipEntry e = new ZipEntry(name);
                out.putNextEntry(e);
                if (name.endsWith("/")) {
                    out.closeEntry();
                } else {
                    out.write(content);
                    out.closeEntry();
                }
            }
            out.flush();
        }
        return file;
    }
}
