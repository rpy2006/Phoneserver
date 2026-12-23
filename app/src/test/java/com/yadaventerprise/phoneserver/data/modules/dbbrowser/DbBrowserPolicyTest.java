package com.yadaventerprise.phoneserver.data.modules.dbbrowser;

import static org.junit.Assert.*;

import org.junit.Test;

public class DbBrowserPolicyTest {

    @Test
    public void validateSql_acceptsReadOnlySelect() {
        assertNull(DbBrowserPolicy.validateSql("SELECT * FROM users", false));
    }

    @Test
    public void validateSql_rejectsWriteWhenReadOnly() {
        assertNotNull(DbBrowserPolicy.validateSql("DELETE FROM users", false));
    }

    @Test
    public void validateSql_rejectsForbiddenStatements() {
        assertNotNull(DbBrowserPolicy.validateSql("ATTACH DATABASE 'x' AS x", true));
        assertNotNull(DbBrowserPolicy.validateSql("PRAGMA load_extension('x')", true));
    }

    @Test
    public void normalizeNameBounds() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < DbBrowserPolicy.NAME_MAX + 10; i++) sb.append('a');
        assertEquals(DbBrowserPolicy.NAME_MAX, DbBrowserPolicy.normalizeName(sb.toString()).length());
        assertEquals("", DbBrowserPolicy.normalizeName("   "));
    }
}
