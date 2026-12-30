package com.yadaventerprise.phoneserver.ui.main;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class GlobalSearchTest {

    @Before
    public void requireSupportedRobolectricRuntime() {
        DataTestSupport.assumeRobolectricRuntimeSupported();
    }

    @Test
    public void indexIncludesEveryDrawerDestinationAndRealSubpages() throws Exception {
        List<GlobalSearch.Entry> entries = GlobalSearch.entries(RuntimeEnvironment.getApplication());
        Set<Integer> ids = new HashSet<>();
        Set<String> titles = new HashSet<>();
        int drawerCount = 0;
        int activityCount = 0;
        String manifest = manifest();

        for (GlobalSearch.Entry entry : entries) {
            assertTrue("duplicate title " + entry.title, titles.add(entry.title));
            if (entry.isDrawerDestination()) {
                drawerCount++;
                assertTrue("duplicate drawer id " + entry.drawerItemId,
                        ids.add(entry.drawerItemId));
                assertNotNull("missing drawer icon", entry.icon);
            } else {
                activityCount++;
                assertFalse("missing activity class for " + entry.title,
                        entry.activityClass == null);
                assertTrue("unregistered activity " + entry.activityClass.getSimpleName(),
                        manifest.contains(entry.activityClass.getName()));
            }
        }
        assertEquals(28, drawerCount);
        assertTrue("expected curated subpages", activityCount >= 20);
    }

    @Test
    public void filteringReturnsActualMatchingDestinations() {
        List<GlobalSearch.Entry> entries = GlobalSearch.entries(RuntimeEnvironment.getApplication());

        assertHas(GlobalSearch.filter(entries, "security"), R.id.nav_drawer_security);
        assertHas(GlobalSearch.filter(entries, "tailscale"), R.id.nav_drawer_network_tailscale);
        assertHas(GlobalSearch.filter(entries, "QR"), R.id.nav_drawer_qr);
        assertHas(GlobalSearch.filter(entries, "settings"), R.id.nav_drawer_settings);
        assertHasTitle(GlobalSearch.filter(entries, "photo backup"), "Photo Backup");
        assertHasTitle(GlobalSearch.filter(entries, "deployments"), "My Deployments");
        assertHasTitle(GlobalSearch.filter(entries, "permission"), "Permission Required");
        assertHasTitle(GlobalSearch.filter(entries, "hosting"), "My Deployments");

        assertTrue(GlobalSearch.filter(entries, "").isEmpty());
        assertTrue(GlobalSearch.filter(entries, "   ").isEmpty());
        assertTrue(GlobalSearch.filter(entries, "no-such-destination-xyz").isEmpty());
    }

    @Test
    public void titleMatchesRankAheadOfAliasOnlyMatches() {
        List<GlobalSearch.Entry> entries = GlobalSearch.entries(RuntimeEnvironment.getApplication());
        List<GlobalSearch.Entry> results = GlobalSearch.filter(entries, "files");
        assertFalse(results.isEmpty());
        assertEquals("Files", results.get(0).title);
    }

    private static void assertHas(List<GlobalSearch.Entry> results, int drawerItemId) {
        for (GlobalSearch.Entry entry : results) {
            if (entry.drawerItemId == drawerItemId) return;
        }
        throw new AssertionError("drawer destination " + drawerItemId + " not in results");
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
