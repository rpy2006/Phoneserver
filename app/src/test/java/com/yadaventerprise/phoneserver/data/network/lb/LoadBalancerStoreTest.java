package com.yadaventerprise.phoneserver.data.network.lb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class LoadBalancerStoreTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final LoadBalancerStore.SecretCodec TEST_CODEC =
            new LoadBalancerStore.SecretCodec() {
                @Override
                public String encrypt(String plain) {
                    return "test:" + Base64.getEncoder().encodeToString(plain.getBytes(StandardCharsets.UTF_8));
                }

                @Override
                public String decrypt(String value) {
                    if (value == null || !value.startsWith("test:")) return "";
                    return new String(Base64.getDecoder().decode(value.substring(5)), StandardCharsets.UTF_8);
                }
            };

    @Test
    public void persistsConfigNodesAndEncryptedSecretsWithoutPlaintextLeaks() throws Exception {
        File file = new File(tmp.getRoot(), "load-balancer.json");
        LoadBalancerStore store = LoadBalancerStore.forTests(file, TEST_CODEC);
        String secret = LoadBalancerStore.generateSecret();
        assertTrue(LoadBalancerStore.isStrongSecret(secret));
        assertFalse(LoadBalancerStore.isStrongSecret("short"));

        LoadBalancerConfig config = store.config();
        config.gatewayEnabled = true;
        config.policy = LoadBalancerConfig.POLICY_WEIGHTED;
        config.allowedHosts.add("192.168.1.8");
        store.saveConfig(config);

        LoadBalancerNode node = new LoadBalancerNode();
        node.id = "node-a";
        node.name = "Living Room";
        node.host = "192.168.1.9";
        node.port = 8080;
        node.weight = 4;
        assertNull(store.addNode(node, secret));

        assertEquals(secret, store.nodeSecret("node-a"));
        assertFalse(new String(java.nio.file.Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
                .contains(secret));

        LoadBalancerNode healthy = node.copy();
        healthy.healthStatus = LoadBalancerNode.HEALTHY;
        healthy.cpuPercent = 27;
        healthy.ramPercent = 41;
        healthy.activeConnections = 3;
        healthy.responseTimeMs = 18;
        store.updateNodeHealth(healthy);

        // Simulate a fresh process reading the encrypted sidecar.
        LoadBalancerStore reopened = LoadBalancerStore.forTests(file, TEST_CODEC);
        assertTrue(reopened.config().gatewayEnabled);
        assertEquals(LoadBalancerConfig.POLICY_WEIGHTED, reopened.config().policy);
        assertEquals(1, reopened.nodes().size());
        LoadBalancerNode loaded = reopened.nodes().get(0);
        assertEquals(LoadBalancerNode.HEALTHY, loaded.healthStatus);
        assertEquals(27, loaded.cpuPercent);
        assertEquals(3, loaded.activeConnections);
        assertEquals(secret, reopened.nodeSecret("node-a"));

        assertNull(reopened.setLocalNodeSecret(secret));
        assertTrue(reopened.hasLocalNodeSecret());
        assertTrue(reopened.verifyLocalNodeSecret(secret));
        assertFalse(reopened.verifyLocalNodeSecret("wrong-secret-value-1234"));
        LoadBalancerStore reopenedAgain = LoadBalancerStore.forTests(file, TEST_CODEC);
        assertTrue(reopenedAgain.verifyLocalNodeSecret(secret));

        reopenedAgain.removeNode("node-a");
        List<LoadBalancerNode> remaining = LoadBalancerStore.forTests(file, TEST_CODEC).nodes();
        assertEquals(0, remaining.size());
        assertEquals("", LoadBalancerStore.forTests(file, TEST_CODEC).nodeSecret("node-a"));
    }

    @Test
    public void updateNodeHealthCannotOverrideUserControlledRoutingFields() throws Exception {
        File file = new File(tmp.getRoot(), "lb.json");
        LoadBalancerStore store = LoadBalancerStore.forTests(file, TEST_CODEC);
        LoadBalancerNode node = new LoadBalancerNode();
        node.id = "node-b";
        node.name = "Garage";
        node.host = "10.0.0.7";
        node.port = 8080;
        assertNull(store.addNode(node, LoadBalancerStore.generateSecret()));

        LoadBalancerNode spoofed = node.copy();
        spoofed.host = "8.8.8.8";
        spoofed.port = 80;
        spoofed.weight = 10;
        spoofed.enabled = false;
        spoofed.cpuPercent = 12;
        store.updateNodeHealth(spoofed);

        LoadBalancerNode loaded = store.findNode("node-b");
        assertNotNull(loaded);
        assertEquals("10.0.0.7", loaded.host);
        assertEquals(8080, loaded.port);
        assertEquals(1, loaded.weight);
        assertTrue(loaded.enabled);
        assertEquals(12, loaded.cpuPercent);
    }
}
