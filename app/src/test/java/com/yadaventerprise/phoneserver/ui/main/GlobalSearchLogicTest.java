package com.yadaventerprise.phoneserver.ui.main;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.R;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

/** Pure-JVM verification of the GlobalSearch index and live filtering rules. */
public class GlobalSearchLogicTest {

    @Test
    public void curatedExtraDestinationsAreRealRegisteredActivitiesWithoutDuplicateTitles() throws Exception {
        List<GlobalSearch.Entry> entries = GlobalSearch.build(stubDrawerRows());
        String manifest = manifest();
        Set<String> titles = new HashSet<>();
        int extraCount = 0;

        for (GlobalSearch.Entry entry : entries) {
            assertTrue("duplicate title " + entry.title, titles.add(entry.title));
            if (!entry.isDrawerDestination()) {
                extraCount++;
                assertTrue("unregistered activity " + entry.activityClass.getName(),
                        manifest.contains(entry.activityClass.getName()));
                assertTrue("missing icon for " + entry.title, entry.iconRes != 0);
                assertTrue("missing aliases for " + entry.title,
                        entry.aliases != null && !entry.aliases.isEmpty());
            }
        }
        assertEquals(34, extraCount);
    }

    @Test
    public void filterMatchesNavigationModulesSettingsAndHosting() {
        List<GlobalSearch.Entry> entries = GlobalSearch.build(stubDrawerRows());

        assertHasTitle(GlobalSearch.filter(entries, "security"), "Security Center");
        assertHasTitle(GlobalSearch.filter(entries, "tailscale"), "Network & Tailscale");
        assertHasTitle(GlobalSearch.filter(entries, "settings"), "Server Settings");
        assertHasTitle(GlobalSearch.filter(entries, "photo backup"), "Photo Backup");
        assertHasTitle(GlobalSearch.filter(entries, "deployments"), "My Deployments");
        assertHasTitle(GlobalSearch.filter(entries, "permission"), "Permission Required");
        assertHasTitle(GlobalSearch.filter(entries, "hosting"), "My Deployments");
        assertHasTitle(GlobalSearch.filter(entries, "battery"), "Battery Optimization");

        assertTrue(GlobalSearch.filter(entries, "").isEmpty());
        assertTrue(GlobalSearch.filter(entries, "   ").isEmpty());
        assertTrue(GlobalSearch.filter(entries, "no-such-destination-xyz").isEmpty());
        assertTrue(GlobalSearch.filter(entries, "a").size() <= GlobalSearch.MAX_RESULTS);
    }

    @Test
    public void exactTitleMatchesRankBeforeAliasOnlyMatches() {
        List<GlobalSearch.Entry> entries = GlobalSearch.build(stubDrawerRows());
        List<GlobalSearch.Entry> results = GlobalSearch.filter(entries, "files");
        assertFalse(results.isEmpty());
        assertEquals("Files", results.get(0).title);
    }

    private static List<DrawerMenuView.RowSpec> stubDrawerRows() {
        return Arrays.asList(
                new DrawerMenuView.RowSpec(R.id.group_drawer_main, R.id.nav_drawer_home, "Home", null),
                new DrawerMenuView.RowSpec(R.id.group_drawer_main, R.id.nav_drawer_dashboard, "Dashboard", null),
                new DrawerMenuView.RowSpec(R.id.group_drawer_main, R.id.nav_drawer_qr, "QR Access", null),
                new DrawerMenuView.RowSpec(R.id.group_drawer_server, R.id.nav_drawer_settings, "Server Settings", null),
                new DrawerMenuView.RowSpec(R.id.group_drawer_server, R.id.nav_drawer_security, "Security Center", null),
                new DrawerMenuView.RowSpec(R.id.group_drawer_network_hosting,
                        R.id.nav_drawer_network_tailscale, "Network & Tailscale", null),
                new DrawerMenuView.RowSpec(R.id.group_drawer_files_services, R.id.nav_drawer_files, "Files", null));
    }

    private static void assertHasTitle(List<GlobalSearch.Entry> results, String title) {
        for (GlobalSearch.Entry entry : results) {
            if (title.equals(entry.title)) return;
        }
        throw new AssertionError("title " + title + " not in results");
    }

    private static String manifest() throws IOException {
        Path start = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            Path candidate = dir.resolve("app/src/main/AndroidManifest.xml");
            if (Files.isRegularFile(candidate)) {
                return new String(Files.readAllBytes(candidate), "UTF-8");
            }
        }
        throw new IOException("AndroidManifest.xml not found");
    }
}
