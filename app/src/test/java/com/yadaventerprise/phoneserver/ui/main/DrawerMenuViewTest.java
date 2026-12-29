package com.yadaventerprise.phoneserver.ui.main;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.LinearLayout;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.testing.DataTestSupport;
import java.util.ArrayList;
import java.util.Arrays;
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
public class DrawerMenuViewTest {

    @Before
    public void requireSupportedRobolectricRuntime() {
        DataTestSupport.assumeRobolectricRuntimeSupported();
    }

    @Test
    public void everyExistingDestinationIsPresentExactlyOnce() {
        List<DrawerMenuView.RowSpec> specs = DrawerMenuView.readMenu(RuntimeEnvironment.getApplication());
        Set<Integer> expected = new HashSet<>(Arrays.asList(
                R.id.nav_drawer_home,
                R.id.nav_drawer_dashboard,
                R.id.nav_drawer_qr,
                R.id.nav_drawer_ai,
                R.id.nav_drawer_settings,
                R.id.nav_drawer_security,
                R.id.nav_drawer_advanced_security,
                R.id.nav_drawer_modules,
                R.id.nav_drawer_system,
                R.id.nav_drawer_watchdog,
                R.id.nav_drawer_processes,
                R.id.nav_drawer_resources,
                R.id.nav_drawer_developer,
                R.id.nav_drawer_advanced_networking,
                R.id.nav_drawer_network_tailscale,
                R.id.nav_drawer_github_hosting,
                R.id.nav_drawer_remote,
                R.id.nav_drawer_files,
                R.id.nav_drawer_sharing,
                R.id.nav_drawer_servers,
                R.id.nav_drawer_projects,
                R.id.nav_drawer_api,
                R.id.nav_drawer_api_docs,
                R.id.nav_drawer_website,
                R.id.nav_drawer_ads,
                R.id.nav_drawer_mail,
                R.id.nav_drawer_dev_docs,
                R.id.nav_drawer_account));
        Set<Integer> actual = new HashSet<>();
        for (DrawerMenuView.RowSpec spec : specs) {
            assertTrue("unknown destination " + spec.id, expected.contains(spec.id));
            assertTrue("duplicate destination " + spec.id, actual.add(spec.id));
            assertNotNull("missing icon for " + spec.title, spec.icon);
            assertFalse("empty title", spec.title.isEmpty());
        }
        assertEquals(expected, actual);
    }

    @Test
    public void requiredGroupsContainTheSpecifiedDestinationsInOrder() {
        List<DrawerMenuView.RowSpec> specs = DrawerMenuView.readMenu(RuntimeEnvironment.getApplication());
        assertGroup(specs, R.id.group_drawer_main,
                R.id.nav_drawer_home, R.id.nav_drawer_dashboard,
                R.id.nav_drawer_qr, R.id.nav_drawer_ai);
        assertGroup(specs, R.id.group_drawer_server,
                R.id.nav_drawer_settings, R.id.nav_drawer_security,
                R.id.nav_drawer_advanced_security);
        assertGroup(specs, R.id.group_drawer_management,
                R.id.nav_drawer_modules, R.id.nav_drawer_system,
                R.id.nav_drawer_watchdog, R.id.nav_drawer_processes,
                R.id.nav_drawer_resources);
        assertGroup(specs, R.id.group_drawer_dev_network,
                R.id.nav_drawer_developer, R.id.nav_drawer_advanced_networking);
    }

    @Test
    public void activeStateAndSearchFilteringWorkOnRenderedRows() {
        LinearLayout container = new LinearLayout(RuntimeEnvironment.getApplication());
        DrawerMenuView menu = new DrawerMenuView(RuntimeEnvironment.getApplication(), container);
        assertEquals(28, menu.getRows().size());
        assertEquals(8, menu.getGroupHeaders().size());

        menu.setActiveItem(R.id.nav_drawer_dashboard);
        assertEquals(R.id.nav_drawer_dashboard, menu.getActiveItemId());
        for (DrawerMenuView.Row row : menu.getRows()) {
            assertEquals(row.id == R.id.nav_drawer_dashboard, row.view.isActivated());
        }

        DrawerMenuView.FilterResult all = menu.filter("");
        assertEquals(28, all.visibleCount);
        for (View header : menu.getGroupHeaders()) {
            assertEquals(View.VISIBLE, header.getVisibility());
        }

        DrawerMenuView.FilterResult security = menu.filter("SECURITY");
        assertTrue(security.visibleCount >= 2);
        assertEquals(View.VISIBLE, findRow(menu, R.id.nav_drawer_security).view.getVisibility());
        assertEquals(View.VISIBLE,
                findRow(menu, R.id.nav_drawer_advanced_security).view.getVisibility());
        assertEquals(View.GONE, findRow(menu, R.id.nav_drawer_home).view.getVisibility());
        assertTrue(security.firstVisibleId >= 0);
        assertEquals(View.GONE, menu.getGroupHeaders().get(0).getVisibility());

        DrawerMenuView.FilterResult none = menu.filter("no-such-destination-xyz");
        assertEquals(0, none.visibleCount);
        assertEquals(-1, none.firstVisibleId);
        for (View header : menu.getGroupHeaders()) {
            assertEquals(View.GONE, header.getVisibility());
        }
    }

    @Test
    public void selectingARenderedRowNotifiesTheListener() {
        LinearLayout container = new LinearLayout(RuntimeEnvironment.getApplication());
        DrawerMenuView menu = new DrawerMenuView(RuntimeEnvironment.getApplication(), container);
        List<Integer> clicked = new ArrayList<>();
        menu.setSelectionListener(clicked::add);
        findRow(menu, R.id.nav_drawer_files).view.performClick();
        assertEquals(1, clicked.size());
        assertEquals(Integer.valueOf(R.id.nav_drawer_files), clicked.get(0));
    }

    private static DrawerMenuView.Row findRow(DrawerMenuView menu, int id) {
        for (DrawerMenuView.Row row : menu.getRows()) {
            if (row.id == id) return row;
        }
        throw new AssertionError("row not found: " + id);
    }

    private static void assertGroup(List<DrawerMenuView.RowSpec> specs, int groupId, int... expectedIds) {
        List<Integer> actual = new ArrayList<>();
        for (DrawerMenuView.RowSpec spec : specs) {
            if (spec.groupId == groupId) actual.add(spec.id);
        }
        List<Integer> expected = new ArrayList<>();
        for (int id : expectedIds) expected.add(id);
        assertEquals("group " + groupId, expected, actual);
    }
}
