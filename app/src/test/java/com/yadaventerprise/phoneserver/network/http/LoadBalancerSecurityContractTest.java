package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.network.lb.LoadBalancerConfig;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.Test;

/** Verifies the security boundaries between public traffic, nodes and management. */
public class LoadBalancerSecurityContractTest {

    @Test
    public void allowedHostsRejectPublicLoopbackAndArbitraryNames() {
        assertEquals("192.168.1.8", LoadBalancerConfig.normalizeHost("192.168.1.8:8080"));
        assertEquals("100.96.1.2", LoadBalancerConfig.normalizeHost("100.96.1.2"));
        assertEquals("phone-b.tailnet.ts.net", LoadBalancerConfig.normalizeHost("phone-b.tailnet.ts.net:8443"));
        assertNull(LoadBalancerConfig.normalizeHost("127.0.0.1"));
        assertNull(LoadBalancerConfig.normalizeHost("169.254.1.1"));
        assertNull(LoadBalancerConfig.normalizeHost("8.8.8.8"));
        assertNull(LoadBalancerConfig.normalizeHost("evil.example.com"));
        assertNull(LoadBalancerConfig.normalizeHost("localhost"));
        assertNull(LoadBalancerConfig.normalizeHost("0.0.0.0"));
    }

    @Test
    public void nodeProbeHeaderMatchesForwarderAndNeverLeaksInSafeJson() throws Exception {
        String forwarder = read("app/src/main/java/com/yadaventerprise/phoneserver/network/http/LoadBalancerForwarder.java");
        assertTrue(forwarder.contains("X-PhoneServer-Cluster-Key: ")
                && forwarder.toLowerCase(java.util.Locale.US)
                        .contains("x-phoneserver-cluster-key: "));
        assertEquals("x-phoneserver-cluster-key", ClusterNodeApi.CLUSTER_KEY_HEADER);
        assertTrue(forwarder.toLowerCase(java.util.Locale.US)
                .contains(ClusterNodeApi.CLUSTER_KEY_HEADER));

        String nodeApi = read("app/src/main/java/com/yadaventerprise/phoneserver/network/http/ClusterNodeApi.java");
        assertTrue(nodeApi.contains("store.verifyLocalNodeSecret(supplied)"));
        assertTrue(nodeApi.contains("DataApi.requireAdmin(auth)"));
        assertFalse(nodeApi.contains("sendJson(context, req, out, 200, store"));
    }

    @Test
    public void gatewayHookRunsBeforeLocalRoutesAndExcludesManagementPaths() throws Exception {
        String server = read("app/src/main/java/com/yadaventerprise/phoneserver/network/http/SimpleHttpServer.java");
        int lb = server.indexOf("LoadBalancerGateway.get().handle(");
        int proxy = server.indexOf("handleReverseProxy(req, out)");
        int dataApi = server.indexOf("DataApi.handle(");
        assertTrue(lb > 0 && proxy > lb && dataApi > proxy);
        assertTrue(LoadBalancerGateway.isManagementPath("/api/v1/cluster/gateway/config"));
        assertFalse(LoadBalancerGateway.isManagementPath("/api/v1/files/report.pdf"));

        String dispatch = read("app/src/main/java/com/yadaventerprise/phoneserver/network/http/DataApi.java");
        assertTrue(dispatch.contains("ClusterNodeApi.handleGateway(context, req, out, auth, parts)"));
        assertTrue(dispatch.contains("ClusterNodeApi.handleNodeHealth(context, req, out, parts)"));
    }

    private static String read(String relative) throws Exception {
        java.nio.file.Path root = Paths.get("").toAbsolutePath();
        for (java.nio.file.Path dir = root; dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("app/src/main/AndroidManifest.xml"))) {
                return new String(Files.readAllBytes(dir.resolve(relative)), StandardCharsets.UTF_8);
            }
        }
        return new String(Files.readAllBytes(root.resolve(relative)), StandardCharsets.UTF_8);
    }
}
