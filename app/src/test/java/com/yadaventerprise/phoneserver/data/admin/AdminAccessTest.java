package com.yadaventerprise.phoneserver.data.admin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.remote.RemotePermissions;
import com.yadaventerprise.phoneserver.data.remote.RemoteRole;
import com.yadaventerprise.phoneserver.data.remote.RemoteUser;
import com.yadaventerprise.phoneserver.data.security.TokenPolicy;
import com.yadaventerprise.phoneserver.network.http.SimpleHttpServer;
import org.junit.Test;

public class AdminAccessTest {

    private static SimpleHttpServer.Request request(String method) {
        SimpleHttpServer.Request req = new SimpleHttpServer.Request();
        req.method = method;
        return req;
    }

    @Test
    public void parsesCookiesIncludingQuotedValues() {
        SimpleHttpServer.Request req = request("GET");
        req.headers.put("cookie", "other=1; ps_admin_session=\"token-value\"; ps_admin_csrf=csrf-value");
        assertEquals("token-value", AdminAccess.cookie(req, AdminAccess.SESSION_COOKIE));
        assertEquals("csrf-value", AdminAccess.cookie(req, AdminAccess.CSRF_COOKIE));
        assertNull(AdminAccess.cookie(request("GET"), AdminAccess.SESSION_COOKIE));
    }

    @Test
    public void csrfIsHashedAndRequiredForUnsafeMethods() {
        String sessionToken = "pst_admin_session";
        String csrf = AdminAccess.csrfToken(sessionToken);
        assertEquals(64, csrf.length());
        assertFalse(csrf.contains(sessionToken));

        assertTrue(AdminAccess.isCsrfValid(request("GET")));
        assertTrue(AdminAccess.isCsrfValid(request("HEAD")));

        SimpleHttpServer.Request missing = request("POST");
        missing.headers.put("cookie", AdminAccess.CSRF_COOKIE + "=" + csrf);
        assertFalse(AdminAccess.isCsrfValid(missing));

        SimpleHttpServer.Request wrong = request("POST");
        wrong.headers.put("cookie", AdminAccess.CSRF_COOKIE + "=" + csrf);
        wrong.headers.put(AdminAccess.CSRF_HEADER, "wrong");
        assertFalse(AdminAccess.isCsrfValid(wrong));

        SimpleHttpServer.Request valid = request("DELETE");
        valid.headers.put("cookie", AdminAccess.CSRF_COOKIE + "=" + csrf);
        valid.headers.put(AdminAccess.CSRF_HEADER, csrf);
        assertTrue(AdminAccess.isCsrfValid(valid));
    }

    @Test
    public void cookieHeadersAreHardened() {
        SimpleHttpServer.Request secure = request("GET");
        secure.secure = true;
        String headers = AdminAccess.cookieHeader(null, secure, "session-token", "csrf-token", 900);
        assertTrue(headers.contains(AdminAccess.SESSION_COOKIE + "=session-token; Path=/"));
        assertFalse("new cookies must not be scoped to /admin",
                headers.contains(AdminAccess.SESSION_COOKIE + "=session-token; Path=/admin"));
        assertTrue("legacy cookies must be cleared",
                headers.contains(AdminAccess.SESSION_COOKIE + "=; Path=/admin; Max-Age=0"));
        assertTrue(headers.contains("HttpOnly"));
        assertTrue(headers.contains("SameSite=Lax"));
        assertTrue(headers.contains("Secure"));
        assertTrue(headers.contains(AdminAccess.CSRF_COOKIE + "=csrf-token"));
        String newCsrfCookie = AdminAccess.CSRF_COOKIE + "=csrf-token";
        assertFalse(headers.substring(headers.indexOf(newCsrfCookie)).contains("HttpOnly"));

        String expired = AdminAccess.expiredCookieHeader();
        assertTrue(expired.contains(AdminAccess.SESSION_COOKIE + "=; Path=/; Max-Age=0; HttpOnly"));
        assertTrue(expired.contains(AdminAccess.CSRF_COOKIE + "=; Path=/; Max-Age=0"));
        assertTrue(expired.contains(AdminAccess.SESSION_COOKIE + "=; Path=/admin; Max-Age=0"));
        assertTrue(expired.contains(AdminAccess.CSRF_COOKIE + "=; Path=/admin; Max-Age=0"));
    }

    @Test
    public void permissionsCombineRoleGrantsAndUserOverrides() {
        RemoteUser user = new RemoteUser();
        user.role = RemoteRole.VIEWER;
        user.grantedPermissions.add(RemotePermissions.USERS_WRITE);
        user.deniedPermissions.add(TokenPolicy.DASHBOARD_READ);

        assertTrue(AdminAccess.hasPermission(user, RemotePermissions.USERS_READ));
        assertTrue(AdminAccess.hasPermission(user, RemotePermissions.USERS_WRITE));
        assertFalse(AdminAccess.hasPermission(user, TokenPolicy.DASHBOARD_READ));
        assertFalse(AdminAccess.hasPermission(user, TokenPolicy.SYSTEM_WRITE));
        assertTrue(AdminAccess.policyFor(user).permissions.contains(RemotePermissions.USERS_WRITE));
    }
}
