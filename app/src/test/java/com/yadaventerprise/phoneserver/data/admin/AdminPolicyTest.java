package com.yadaventerprise.phoneserver.data.admin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.remote.RemotePermissions;
import com.yadaventerprise.phoneserver.data.remote.RemoteRole;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

public class AdminPolicyTest {

    @Test
    public void catalogContainsEveryRequestedRouteOnce() {
        List<AdminCatalog.Route> routes = AdminCatalog.all();
        assertEquals(18, routes.size());
        Set<String> paths = new HashSet<>();
        for (AdminCatalog.Route route : routes) {
            assertTrue("duplicate route " + route.path, paths.add(route.path));
            assertTrue("missing permission for " + route.path, !route.permission.isEmpty());
            assertTrue("missing API for " + route.path, !route.api.isEmpty());
            assertTrue("unimplemented route " + route.path, route.implemented);
            assertNotNull(route.toJson());
        }
        assertEquals(routes.get(0).path, AdminCatalog.forPath("/admin/").path);
        assertEquals("/admin/users", AdminCatalog.forPath("/admin/users/").path);
        assertEquals("/admin/website", AdminCatalog.forPath("/admin/website/").path);
        assertEquals(null, AdminCatalog.forPath("/admin/not-a-page"));
    }

    @Test
    public void superAdminReceivesEveryBackendPermission() {
        Set<String> permissions = AdminRole.permissionsForRole(AdminRole.SUPER_ADMIN);
        assertTrue(AdminRole.isValid(AdminRole.SUPER_ADMIN));
        assertTrue(permissions.containsAll(AdminRole.allPermissions()));
        assertTrue(permissions.contains(TokenPolicy.SYSTEM_WRITE));
        assertTrue(permissions.contains(RemotePermissions.ADMIN_SESSION));
        assertEquals("Super Admin", AdminRole.displayName(RemoteRole.OWNER));
    }

    @Test
    public void administratorCannotChangeRolesOrElevatedAiSettings() {
        Set<String> permissions = AdminRole.permissionsForRole(AdminRole.ADMINISTRATOR);
        assertTrue(permissions.contains(TokenPolicy.SYSTEM_WRITE));
        assertTrue(permissions.contains(RemotePermissions.USERS_WRITE));
        assertTrue(permissions.contains(RemotePermissions.SETTINGS_WRITE));
        assertTrue(permissions.contains(TokenPolicy.TOKENS_MANAGE));
        assertFalse(permissions.contains(RemotePermissions.ROLES_WRITE));
        assertFalse(permissions.contains(TokenPolicy.AI_ACTIONS));
        assertFalse(permissions.contains(TokenPolicy.AI_SETTINGS_WRITE));
    }

    @Test
    public void specialistRolesAreScoped() {
        Set<String> developer = AdminRole.permissionsForRole(AdminRole.DEVELOPER);
        assertTrue(developer.contains(TokenPolicy.DEVELOPER_WRITE));
        assertTrue(developer.contains(TokenPolicy.WEBHOOKS_WRITE));
        assertTrue(developer.contains(TokenPolicy.TOKENS_MANAGE));
        assertFalse(developer.contains(RemotePermissions.USERS_WRITE));

        Set<String> security = AdminRole.permissionsForRole(AdminRole.SECURITY_MANAGER);
        assertTrue(security.contains(TokenPolicy.SYSTEM_WRITE));
        assertTrue(security.contains(RemotePermissions.USERS_WRITE));
        assertTrue(security.contains(RemotePermissions.AUDIT_READ));
        assertFalse(security.contains(TokenPolicy.AI_SETTINGS_WRITE));

        Set<String> publisher = AdminRole.permissionsForRole(AdminRole.PUBLISHER_MANAGER);
        assertTrue(publisher.contains(TokenPolicy.ADS_WRITE));
        assertTrue(publisher.contains(TokenPolicy.MAIL_WRITE));
        assertFalse(publisher.contains(TokenPolicy.SYSTEM_WRITE));
    }

    @Test
    public void viewerIsReadOnly() {
        Set<String> permissions = AdminRole.permissionsForRole(AdminRole.VIEWER);
        assertTrue(permissions.contains(TokenPolicy.DASHBOARD_READ));
        assertTrue(permissions.contains(RemotePermissions.AUDIT_READ));
        assertFalse(permissions.contains(TokenPolicy.SYSTEM_WRITE));
        assertFalse(permissions.contains(RemotePermissions.USERS_WRITE));
        assertFalse(permissions.contains(RemotePermissions.SETTINGS_WRITE));
        assertFalse(permissions.contains(RemotePermissions.ROLES_WRITE));
        assertFalse(permissions.contains(TokenPolicy.TOKENS_MANAGE));
        assertFalse(permissions.contains(TokenPolicy.AI_SETTINGS_WRITE));
    }

    @Test
    public void newRolesAreRecognized() {
        assertTrue(RemoteRole.isValid(RemoteRole.SUPER_ADMIN));
        assertTrue(RemoteRole.isValid(RemoteRole.DEVELOPER));
        assertTrue(RemoteRole.isValid(RemoteRole.SECURITY_MANAGER));
        assertTrue(RemoteRole.isValid(RemoteRole.PUBLISHER_MANAGER));
        assertTrue(RemotePermissions.ALL.contains(RemotePermissions.ADMIN_SESSION));
        assertTrue(TokenPolicy.allPermissions().contains(TokenPolicy.SYSTEM_WRITE));
    }
}
