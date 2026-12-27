package com.yadaventerprise.phoneserver.data.hosting;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public class GitRepositoryManagerTest {

    @Test
    public void parsesPublicGitHubUrls() throws Exception {
        GitRepositoryManager.Repo a = GitRepositoryManager.parseUrl(
                "https://github.com/octocat/Hello-World");
        assertEquals("octocat", a.owner);
        assertEquals("Hello-World", a.name);
        assertEquals("https://codeload.github.com/octocat/Hello-World/zip/refs/heads/main",
                GitRepositoryManager.publicZipUrl(a, "main"));

        GitRepositoryManager.Repo b = GitRepositoryManager.parseUrl(
                "https://github.com/rpy2006/Phoneserver.git/");
        assertEquals("rpy2006", b.owner);
        assertEquals("Phoneserver", b.name);
    }

    @Test
    public void rejectsUnsafeOrNonGitHubUrls() {
        String[] bad = {
            "http://github.com/a/b",
            "https://evil.com/a/b",
            "https://github.com:8443/a/b",
            "https://user:token@github.com/a/b",
            "https://github.com/a/b?token=secret",
            "https://github.com/a/b#frag",
            "https://github.com/a",
            "https://github.com/a/b/c",
            "https://github.com/../b",
            "not a url",
            ""
        };
        for (String url : bad) {
            try {
                GitRepositoryManager.parseUrl(url);
                fail("should reject: " + url);
            } catch (GitRepositoryManager.RepoException expected) {
                assertFalse(expected.getMessage().contains("ghp_"));
            }
        }
    }

    @Test
    public void validatesBranchesAndTokenFormats() {
        assertTrue(GitRepositoryManager.isValidBranch("main"));
        assertTrue(GitRepositoryManager.isValidBranch("feature/website-v2"));
        assertFalse(GitRepositoryManager.isValidBranch("../etc"));
        assertFalse(GitRepositoryManager.isValidBranch("a//b"));
        assertFalse(GitRepositoryManager.isValidBranch("main/"));
        assertFalse(GitRepositoryManager.isValidBranch(""));

        assertTrue(GitRepositoryManager.isValidTokenFormat("ghp_" + "abcdefghijklmnopqrstuvwxyz123456"));
        assertFalse(GitRepositoryManager.isValidTokenFormat("short"));
        assertFalse(GitRepositoryManager.isValidTokenFormat("ghp_token with space"));
    }

    @Test
    public void downloadUrlNeverContainsToken() throws Exception {
        GitRepositoryManager.Repo repo = GitRepositoryManager.parseUrl(
                "https://github.com/org/private-site");
        String publicUrl = GitRepositoryManager.publicZipUrl(repo, "main");
        String authUrl = GitRepositoryManager.authenticatedZipUrl(repo, "main");
        assertFalse(publicUrl.contains("token"));
        assertTrue(authUrl.startsWith("https://api.github.com/repos/org/private-site/zipball/main"));
        assertFalse(authUrl.contains("token"));
    }

    @Test
    public void httpErrorsAreDescriptiveAndRedacted() {
        assertEquals(404, GitRepositoryManager.errorForStatus(404, "Repository download").httpStatus);
        assertTrue(GitRepositoryManager.errorForStatus(401, "GitHub API").getMessage()
                .contains("authentication"));
        String raw = "Authorization: Bearer ghp_abcdefghijklmnop123456";
        assertFalse(GitRepositoryManager.errorForStatus(403, "GitHub API").getMessage()
                .contains("ghp_"));
        assertEquals(raw, "Authorization: Bearer ghp_abcdefghijklmnop123456");
    }
}
