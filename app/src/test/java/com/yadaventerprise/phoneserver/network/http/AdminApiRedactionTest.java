package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.security.AdminSession;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

/** Plain-JVM checks for admin-panel redaction and CSRF rules (run on every host). */
public class AdminApiRedactionTest {

    @Test
    public void safeTextMasksIpsAndRedactsCredentialMaterial() {
        String out = AdminApi.safeText("client 192.0.2.44 token=abc123 password: hunter2 user@example.com", 500);
        assertFalse(out.contains("192.0.2.44"));
        assertTrue(out.contains("192.0.*.*"));
        assertFalse(out.contains("abc123"));
        assertFalse(out.contains("hunter2"));
        assertFalse(out.contains("user@example.com"));
        assertTrue(out.contains("[redacted]"));
    }

    @Test
    public void safeTextBoundsLength() {
        String out = AdminApi.safeText("0123456789", 5);
        assertTrue(out.startsWith("01234"));
        assertTrue(out.endsWith("..."));
        assertEquals("", AdminApi.safeText(null, 10));
    }

    @Test
    public void csrfRequiresMatchingTokenAndSameOrigin() {
        AdminSession session = new AdminSession();
        session.csrfToken = "csrf-value";
        Map<String, String> headers = new HashMap<String, String>();
        headers.put(AdminApi.CSRF_HEADER, session.csrfToken);
        SimpleHttpServer.Request req = req(headers);
        assertTrue(AdminApi.csrfValid(req, session));

        headers.put("origin", "http://localhost:8080");
        headers.put("host", "localhost:8080");
        assertTrue(AdminApi.csrfValid(req, session));

        headers.put("origin", "https://evil.example");
        assertFalse(AdminApi.csrfValid(req, session));

        headers.remove("origin");
        headers.put(AdminApi.CSRF_HEADER, "wrong-token");
        assertFalse(AdminApi.csrfValid(req, session));

        headers.remove(AdminApi.CSRF_HEADER);
        assertFalse(AdminApi.csrfValid(req, session));

        session.csrfToken = "";
        headers.put(AdminApi.CSRF_HEADER, "anything");
        assertFalse(AdminApi.csrfValid(req, session));
    }

    @Test
    public void cookieParsingIsolatesNamedSessionCookie() {
        String header = "other=1; ps_admin_session=abc.def; theme=dark";
        assertEquals("abc.def", AdminApi.cookie(header, AdminApi.SESSION_COOKIE));
        assertNull(AdminApi.cookie(header, "missing"));
        assertNull(AdminApi.cookie(null, AdminApi.SESSION_COOKIE));
    }

    @Test
    public void overviewProjectionsMaskAddressesAndQuerySecrets() throws Exception {
        JSONObject source = new JSONObject()
                .put("localAddress", "192.0.2.44")
                .put("publicAddress", "https://198.51.100.7:8443")
                .put("uptimeMillis", 1234)
                .put("listeners", new JSONObject()
                        .put("http", new JSONObject().put("running", true).put("port", 8080)
                                .put("localUrl", "http://192.0.2.44:8080"))
                        .put("https", new JSONObject().put("enabledInConfig", true).put("port", 8443)
                                .put("localUrl", "https://192.0.2.44:8443")
                                .put("publicUrl", "https://198.51.100.7:8443")
                                .put("certificateFingerprint", "should-not-appear")))
                .put("addresses", new JSONArray().put(new JSONObject()
                        .put("interface", "wlan0").put("address", "192.0.2.44")
                        .put("family", "IPv4").put("kind", "WIFI")))
                .put("remoteAccess", new JSONObject().put("enabled", true));
        JSONObject projected = AdminApi.redactedNetworkJson(source);
        assertFalse(projected.toString().contains("192.0.2.44"));
        assertFalse(projected.toString().contains("198.51.100.7"));
        assertFalse(projected.toString().contains("certificateFingerprint"));
        assertEquals("192.0.*.*", projected.optString("localAddress"));
        assertEquals("192.0.*.*", projected.getJSONArray("addresses").getJSONObject(0).optString("address"));
        assertEquals("http://192.0.*.*:8080",
                projected.getJSONObject("listeners").getJSONObject("http").optString("localUrl"));

        JSONObject connections = new JSONObject()
                .put("activeCount", 1)
                .put("recent", new JSONArray().put(new JSONObject()
                        .put("ip", "203.0.113.9")
                        .put("path", "/api/v1/files?token=supersecret")
                        .put("method", "GET")));
        JSONObject connOut = AdminApi.redactedConnectionsJson(connections);
        assertFalse(connOut.toString().contains("203.0.113.9"));
        assertFalse(connOut.toString().contains("supersecret"));
        assertEquals("203.0.*.*", connOut.getJSONArray("recent").getJSONObject(0).optString("ip"));
    }

    @Test
    public void sectionBlockHelpersSanitizeEveryCellAndRow() throws Exception {
        JSONArray rows = AdminApi.kvRows("Local address", "192.0.2.44",
                "Token", "token=leakme", "Count", 7);
        assertFalse(rows.toString().contains("192.0.2.44"));
        assertFalse(rows.toString().contains("leakme"));
        assertEquals(7, rows.getJSONArray(2).getInt(1));

        JSONArray blocks = new JSONArray();
        AdminApi.tableBlock(blocks, "Table", "", new String[] {"ip", "detail"},
                new JSONArray().put(new JSONObject().put("ip", "192.0.2.44")
                        .put("detail", "password: hunter2").put("extra", "ignored")));
        JSONObject row = blocks.getJSONObject(0).getJSONArray("rows").getJSONObject(0);
        assertEquals("192.0.*.*", row.optString("ip"));
        assertFalse(row.toString().contains("hunter2"));
        assertFalse(row.toString().contains("extra"));
    }

    @Test
    public void commandsDeclareImplementationAndState() throws Exception {
        JSONObject cmd = AdminApi.cmd("server-stop", "Stop server", "Infrastructure",
                "infrastructure", true, false);
        assertTrue(cmd.optBoolean("implemented"));
        assertFalse(cmd.optBoolean("available"));
        assertTrue(cmd.optBoolean("destructive"));
        assertEquals("infrastructure", cmd.optString("section"));
    }

    @Test
    public void everyAdminSectionHasLabelAndNavigationCommand() throws Exception {
        assertEquals(13, AdminApi.ADMIN_SECTIONS.length);
        assertEquals(14, AdminApi.SECTION_LABELS.size());
        for (String section : AdminApi.ADMIN_SECTIONS) {
            String label = AdminApi.SECTION_LABELS.get(section);
            assertTrue("missing label for " + section, label != null && !label.isEmpty());
            JSONObject command = AdminApi.cmd("open-" + section, "Open " + label,
                    "Navigation", section, false, true);
            assertTrue(command.optBoolean("implemented"));
            assertTrue(command.optBoolean("available"));
            assertEquals(section, command.optString("section"));
        }
        assertEquals("General Settings", AdminApi.SECTION_LABELS.get("general"));
        assertEquals("Account and Permissions", AdminApi.SECTION_LABELS.get("permissions"));
    }

    private static SimpleHttpServer.Request req(Map<String, String> headers) {
        SimpleHttpServer.Request r = new SimpleHttpServer.Request();
        r.method = "POST";
        r.path = "/api/v1/admin/security/scan";
        r.headers = headers;
        r.body = new byte[0];
        r.remoteIp = "127.0.0.1";
        r.secure = false;
        return r;
    }
}
