package com.yadaventerprise.phoneserver.ui.main;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.R;
import org.junit.Test;

public class DrawerSearchTest {

    @Test
    public void emptyQueryShowsEveryDestination() {
        assertTrue(DrawerSearch.matches("", "Files", "files file manager"));
        assertTrue(DrawerSearch.matches("   ", "Mail", "mail email"));
    }

    @Test
    public void titleMatchIsCaseInsensitive() {
        assertTrue(DrawerSearch.matches("API DOCS", "API Docs", "api docs documentation"));
        assertTrue(DrawerSearch.matches("web", "Website Editor", "website editor site pages web"));
    }

    @Test
    public void allQueryTokensMustMatch() {
        assertTrue(DrawerSearch.matches("api docs", "API Docs", "api docs documentation"));
        assertFalse(DrawerSearch.matches("api mail", "API Docs", "api docs documentation"));
    }

    @Test
    public void aliasesMatchCommonPhrases() {
        assertTrue(DrawerSearch.matches("file manager", "Files",
                DrawerSearch.aliasesFor(R.id.nav_drawer_files)));
        assertTrue(DrawerSearch.matches("scanner", "QR Access",
                DrawerSearch.aliasesFor(R.id.nav_drawer_qr)));
        assertTrue(DrawerSearch.matches("email", "Mail",
                DrawerSearch.aliasesFor(R.id.nav_drawer_mail)));
        assertTrue(DrawerSearch.matches("photo backup", "Modules",
                DrawerSearch.aliasesFor(R.id.nav_drawer_modules)));
        assertTrue(DrawerSearch.matches("status page", "Modules",
                DrawerSearch.aliasesFor(R.id.nav_drawer_modules)));
        assertTrue(DrawerSearch.matches("notification hub", "Modules",
                DrawerSearch.aliasesFor(R.id.nav_drawer_modules)));
        assertTrue(DrawerSearch.matches("automation rules", "Modules",
                DrawerSearch.aliasesFor(R.id.nav_drawer_modules)));
        assertTrue(DrawerSearch.matches("website hosting", "Modules",
                DrawerSearch.aliasesFor(R.id.nav_drawer_modules)));
        assertTrue(DrawerSearch.matches("media server", "Modules",
                DrawerSearch.aliasesFor(R.id.nav_drawer_modules)));
    }
}
