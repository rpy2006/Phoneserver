package com.yadaventerprise.phoneserver.data.hosting;

import static org.junit.Assert.*;

import com.yadaventerprise.phoneserver.data.security.InMemorySecretBox;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class DeploymentStorageTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void persistsConfigAndRecordsEveryTransition() throws Exception {
        DeploymentStorage store = newStore();
        DeploymentConfig config = sample("dpl_one", 19010);
        assertTrue(store.save(config, true));
        assertTrue(store.transition(config.id, DeploymentStatus.DOWNLOADING, "Starting download"));
        assertTrue(store.transition(config.id, DeploymentStatus.VALIDATING, "Checking ZIP"));
        assertTrue(store.transition(config.id, DeploymentStatus.DETECTING, "index.html"));
        assertTrue(store.transition(config.id, DeploymentStatus.RUNNING, "Published"));

        DeploymentConfig reloaded = store.get("dpl_one");
        assertEquals("my-site", reloaded.projectName);
        assertEquals("main", reloaded.branch);
        assertEquals("abc123", reloaded.commitHash);
        assertEquals("src", reloaded.sourceDir);
        assertEquals("dist", reloaded.buildDir);
        assertEquals("static", reloaded.runtime);
        assertEquals("npm run build", reloaded.buildCommand);
        assertEquals("npm run start", reloaded.startCommand);
        assertEquals(19010, reloaded.internalPort);
        assertEquals(DeploymentStatus.RUNNING, reloaded.status);
        assertEquals("s3cr3t-env-value", reloaded.env.get("API_KEY"));
        assertTrue(reloaded.createdAt > 0);
        assertTrue(reloaded.updatedAt >= reloaded.createdAt);

        JSONArray events = store.events("dpl_one");
        assertEquals(4, events.length());
        assertEquals("QUEUED", events.getJSONObject(0).getString("from"));
        assertEquals("RUNNING", events.getJSONObject(3).getString("to"));
    }

    @Test
    public void preservesTransitionHistoryAcrossMultipleDeployments() throws Exception {
        DeploymentStorage store = newStore();
        store.save(sample("dpl_first", 19020), true);
        store.save(sample("dpl_second", 19021), true);
        assertTrue(store.transition("dpl_first", DeploymentStatus.DOWNLOADING, "Fetching first"));
        assertTrue(store.transition("dpl_second", DeploymentStatus.VALIDATING, "Checking second"));
        assertTrue(store.transition("dpl_first", DeploymentStatus.RUNNING, "Published first"));

        assertEquals(2, store.events("dpl_first").length());
        assertEquals(1, store.events("dpl_second").length());
        assertEquals(3, store.allEvents(50).length());
    }

    @Test
    public void encryptsConfigAndGitHubTokenAtRest() throws Exception {
        File dir = tmp.newFolder("secure");
        DeploymentStorage store = new DeploymentStorage(dir, new InMemorySecretBox());
        DeploymentConfig config = sample("dpl_secret", 19011);
        config.env.put("API_KEY", "DO_NOT_APPEAR_IN_PLAINTEXT_98765");
        assertTrue(store.save(config, true));
        assertTrue(store.setGitHubToken("ghp_" + "abcdefghijklmnopqrstuvwxyz123456"));
        assertEquals("ghp_" + "abcdefghijklmnopqrstuvwxyz123456", store.getGitHubToken());

        String deploymentsRaw = new String(Files.readAllBytes(
                new File(dir, "deployments.json").toPath()), StandardCharsets.UTF_8);
        String credentialRaw = new String(Files.readAllBytes(
                new File(dir, "github-credential.json").toPath()), StandardCharsets.UTF_8);
        assertTrue(deploymentsRaw.startsWith("ENC:"));
        assertFalse(deploymentsRaw.contains("DO_NOT_APPEAR_IN_PLAINTEXT_98765"));
        assertFalse(credentialRaw.contains("ghp_"));

        JSONObject publicJson = store.get("dpl_secret").toPublicJson();
        assertFalse(publicJson.toString().contains("DO_NOT_APPEAR_IN_PLAINTEXT_98765"));
        assertTrue(publicJson.getJSONArray("envKeys").toString().contains("API_KEY"));
        store.removeGitHubToken();
        assertFalse(store.hasGitHubToken());
    }

    @Test
    public void redactsSecretsFromTransitionReasons() throws Exception {
        DeploymentStorage store = newStore();
        DeploymentConfig config = sample("dpl_redact", 19012);
        config.env.put("TOKEN", "TOPSECRETVALUE123");
        store.save(config, true);
        store.transition(config.id, DeploymentStatus.FAILED,
                "failed with TOKEN=TOPSECRETVALUE123");
        String json = store.events("dpl_redact").toString();
        assertFalse(json.contains("TOPSECRETVALUE123"));
        assertTrue(json.contains("[REDACTED]"));
    }

    @Test
    public void detectsPortCollisionsAndReservesServicePorts() throws Exception {
        DeploymentStorage store = newStore();
        assertFalse(store.isPortAvailable(8080, ""));
        assertFalse(store.isPortAvailable(8443, ""));
        assertFalse(store.isPortAvailable(4040, ""));
        assertTrue(store.isPortAvailable(19123, ""));
        DeploymentConfig one = sample("dpl_a", 19123);
        store.save(one, true);
        assertFalse(store.isPortAvailable(19123, ""));
        assertTrue(store.isPortAvailable(19123, "dpl_a"));
        int allocated = store.allocatePort();
        assertTrue(allocated >= DeploymentStorage.MIN_INTERNAL_PORT);
        assertTrue(allocated <= DeploymentStorage.MAX_INTERNAL_PORT);
        assertNotEquals(19123, allocated);
    }

    @Test
    public void validatesIdsAndEnvKeys() {
        assertTrue(DeploymentStorage.isValidId("dpl_abc123"));
        assertFalse(DeploymentStorage.isValidId("../etc/passwd"));
        assertTrue(DeploymentConfig.isValidEnvKey("MY_VAR_1"));
        assertFalse(DeploymentConfig.isValidEnvKey("1BAD"));
        assertFalse(DeploymentConfig.isValidEnvKey("A=B"));
        assertTrue(DeploymentConfig.isValidVisibility("private"));
        assertTrue(DeploymentConfig.isValidVisibility("password"));
        assertFalse(DeploymentConfig.isValidVisibility("world"));
    }

    @Test
    public void loggerRedactsAndCapsLines() {
        DeploymentLogger logger = new DeploymentLogger(new File(tmp.getRoot(), "logs"));
        logger.info("dpl_log", "Authorization: Bearer ghp_abcdefghijklmnop123456",
                "ghp_abcdefghijklmnop123456");
        logger.error("dpl_log", "secret=ABCDEF123456 value leaked", "ABCDEF123456");
        String joined = String.join("\n", logger.lines("dpl_log", 50));
        assertFalse(joined.contains("ghp_abcdefghijklmnop123456"));
        assertFalse(joined.contains("ABCDEF123456"));
        assertTrue(joined.contains("[REDACTED]"));
        assertEquals(2, logger.read("dpl_log", 50).length());
        java.util.Map<String, String> headers = new java.util.HashMap<>();
        headers.put("Authorization", "Bearer abcdefgh1234");
        assertFalse(SecretRedactor.redactHeaders(headers).contains("abcdefgh1234"));
    }

    private DeploymentStorage newStore() throws Exception {
        return new DeploymentStorage(tmp.newFolder("store-" + System.nanoTime()),
                new InMemorySecretBox());
    }

    private static DeploymentConfig sample(String id, int port) {
        DeploymentConfig c = new DeploymentConfig();
        c.id = id;
        c.projectName = "my-site";
        c.repoUrl = "https://github.com/octocat/Hello-World";
        c.branch = "main";
        c.commitHash = "abc123";
        c.sourceDir = "src";
        c.buildDir = "dist";
        c.runtime = "static";
        c.buildCommand = "npm run build";
        c.startCommand = "npm run start";
        c.internalPort = port;
        c.status = DeploymentStatus.QUEUED;
        c.env.put("API_KEY", "s3cr3t-env-value");
        return c;
    }
}
