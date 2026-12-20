package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.remote.RemoteRole;
import org.junit.Test;

/**
 * Pure decision logic for the Phase 9 zero-trust pipeline. These tests need no
 * Android runtime, so they run on every host (unlike the Robolectric end-to-end
 * tests in {@link ZeroTrustPipelineTest}, which are skipped where SQLite's
 * native backend is unavailable).
 */
public class ZeroTrustPolicyTest {

    @Test
    public void sensitiveSurfacesAreClassified() {
        assertEquals(ZeroTrustPipeline.Surface.API_V1,
                ZeroTrustPipeline.classify("/api/v1/projects", "GET"));
        assertEquals(ZeroTrustPipeline.Surface.REMOTE_API,
                ZeroTrustPipeline.classify("/api/v1/remote/auth/login", "POST"));
        assertEquals(ZeroTrustPipeline.Surface.PAIRING,
                ZeroTrustPipeline.classify("/api/pair", "POST"));
        assertEquals(ZeroTrustPipeline.Surface.WEBDAV,
                ZeroTrustPipeline.classify("/dav/folder/file.txt", "PUT"));
        assertEquals(ZeroTrustPipeline.Surface.SHARE,
                ZeroTrustPipeline.classify("/s/abc123", "GET"));
        assertEquals(ZeroTrustPipeline.Surface.UPLOAD,
                ZeroTrustPipeline.classify("/api/upload/chunk", "POST"));
        assertEquals(ZeroTrustPipeline.Surface.FILES,
                ZeroTrustPipeline.classify("/files/notes.txt", "GET"));
        assertEquals(ZeroTrustPipeline.Surface.FILES,
                ZeroTrustPipeline.classify("/api/browse", "GET"));
        assertEquals(ZeroTrustPipeline.Surface.FILES,
                ZeroTrustPipeline.classify("/api/versions/a", "GET"));
        assertEquals(ZeroTrustPipeline.Surface.LEGACY_API,
                ZeroTrustPipeline.classify("/api/stats", "GET"));
        assertEquals(ZeroTrustPipeline.Surface.PUBLIC,
                ZeroTrustPipeline.classify("/", "GET"));
        assertEquals(ZeroTrustPipeline.Surface.PUBLIC,
                ZeroTrustPipeline.classify("/status", "GET"));
    }

    @Test
    public void sqlWriteStatementsAreDetected() {
        assertFalse(ZeroTrustPipeline.sqlRequiresWrite("SELECT * FROM notes"));
        assertFalse(ZeroTrustPipeline.sqlRequiresWrite("  select id from t where x=1 "));
        assertTrue(ZeroTrustPipeline.sqlRequiresWrite("INSERT INTO notes VALUES (1)"));
        assertTrue(ZeroTrustPipeline.sqlRequiresWrite("UPDATE notes SET title='x'"));
        assertTrue(ZeroTrustPipeline.sqlRequiresWrite("DELETE FROM notes"));
        assertTrue(ZeroTrustPipeline.sqlRequiresWrite("REPLACE INTO notes VALUES (1)"));
        assertTrue(ZeroTrustPipeline.sqlRequiresWrite("CREATE TABLE x(a)"));
        assertTrue(ZeroTrustPipeline.sqlRequiresWrite("DROP TABLE notes"));
        assertTrue(ZeroTrustPipeline.sqlRequiresWrite("ALTER TABLE notes ADD COLUMN b"));
    }

    @Test
    public void adminOnlyGuardsAreConservative() {
        DataApi.Auth admin = new DataApi.Auth();
        admin.admin = true;
        assertTrue(ZeroTrustPipeline.canCreateAdminToken(admin));
        assertTrue(ZeroTrustPipeline.allowsBlankOwner(admin));

        DataApi.Auth viewer = new DataApi.Auth();
        viewer.admin = false;
        assertFalse(ZeroTrustPipeline.canCreateAdminToken(viewer));
        assertFalse(ZeroTrustPipeline.allowsBlankOwner(viewer));
        assertFalse(ZeroTrustPipeline.canCreateAdminToken(null));
        assertFalse(ZeroTrustPipeline.allowsBlankOwner(null));
    }

    @Test
    public void remoteRolesCannotBeAssignedAboveTheCaller() {
        assertTrue(ZeroTrustPipeline.canAssignRemoteRole(
                RemoteRole.OWNER, false, RemoteRole.ADMINISTRATOR));
        assertTrue(ZeroTrustPipeline.canAssignRemoteRole(
                RemoteRole.MANAGER, false, RemoteRole.VIEWER));
        assertTrue(ZeroTrustPipeline.canAssignRemoteRole(
                RemoteRole.VIEWER, false, RemoteRole.VIEWER));
        assertFalse(ZeroTrustPipeline.canAssignRemoteRole(
                RemoteRole.VIEWER, false, RemoteRole.MANAGER));
        assertFalse(ZeroTrustPipeline.canAssignRemoteRole(
                RemoteRole.DEVICE, false, RemoteRole.VIEWER));
        assertFalse(ZeroTrustPipeline.canAssignRemoteRole("", false, RemoteRole.VIEWER));
        assertFalse(ZeroTrustPipeline.canAssignRemoteRole(RemoteRole.MANAGER, false, ""));
        assertTrue(ZeroTrustPipeline.canAssignRemoteRole("", true, RemoteRole.OWNER));
    }

    @Test
    public void denialJsonIncludesStableCodeAndEscapesReason() {
        ZeroTrustPipeline.Decision decision = ZeroTrustPipeline.Decision.deny(
                ZeroTrustPipeline.Surface.FILES, 403,
                ZeroTrustPipeline.CODE_IP_BLOCKED, "this IP address is blocked");
        String json = ZeroTrustPipeline.denialJson(decision);
        assertTrue(json.contains("\"code\":\"" + ZeroTrustPipeline.CODE_IP_BLOCKED + "\""));
        assertTrue(json.contains("this IP address is blocked"));

        ZeroTrustPipeline.Decision quoted = ZeroTrustPipeline.Decision.deny(
                ZeroTrustPipeline.Surface.PUBLIC, 403, "code", "reason \"quoted\" value");
        assertTrue(ZeroTrustPipeline.denialJson(quoted).contains("\\\"quoted\\\""));
    }
}
