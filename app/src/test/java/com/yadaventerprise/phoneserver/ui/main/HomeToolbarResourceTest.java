package com.yadaventerprise.phoneserver.ui.main;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.junit.Test;

/** Pure-JVM verification of the simplified Home toolbar and integrated search bar. */
public class HomeToolbarResourceTest {

    @Test
    public void homeToolbarRemovesTitleStandaloneSearchAndOverflowMenu() throws Exception {
        String home = read("res/layout/fragment_home.xml");
        String homeJava = read("java/com/yadaventerprise/phoneserver/ui/main/HomeFragment.java");

        assertFalse(home.contains("android:text=\"PhoneServer\""));
        assertFalse(home.contains("@+id/search_button"));
        assertFalse(home.contains("@+id/overflow_button"));
        assertFalse(home.contains("ic_more_vert"));
        assertFalse(homeJava.contains("showOverflowMenu"));
        assertFalse(homeJava.contains("R.id.search_button"));
        assertFalse(homeJava.contains("R.id.overflow_button"));
        assertFalse(homeJava.contains("PopupMenu"));

        assertTrue(home.contains("@+id/menu_button"));
        assertTrue(home.contains("android:src=\"@drawable/ic_menu\""));
        assertTrue(home.contains("@dimen/touch_target_standard"));
        assertTrue(home.contains("@dimen/icon_toolbar_padding"));
        assertTrue(home.contains("@color/app_bg"));
    }

    @Test
    public void integratedSearchBarMatchesDarkGreenSpecAndFitsToolbar() throws Exception {
        String home = read("res/layout/fragment_home.xml");
        String drawable = read("res/drawable/bg_home_search_bar.xml");
        String colors = read("res/values/colors.xml");
        String row = read("res/layout/item_global_search_row.xml");

        assertTrue(home.contains("@+id/home_search_bar"));
        assertTrue(home.contains("android:layout_width=\"0dp\""));
        assertTrue(home.contains("android:layout_weight=\"1\""));
        assertTrue(home.contains("@drawable/bg_home_search_bar"));
        assertTrue(home.contains("@+id/home_search_input"));
        assertTrue(home.contains("Search PhoneServer..."));
        assertTrue(home.contains("@+id/home_search_clear"));
        assertTrue(home.contains("@+id/home_search_panel"));
        assertTrue(home.contains("@+id/home_search_results"));
        assertTrue(home.contains("@+id/home_search_empty"));
        assertTrue(home.contains("@+id/home_content"));
        assertTrue(home.contains("app:tint=\"@color/icon_mint\""));
        assertTrue(home.contains("android:tag=\"ui_icon\""));

        assertTrue(drawable.contains("@color/search_bar_bg"));
        assertTrue(drawable.contains("@color/search_bar_border"));
        assertTrue(colors.contains("<color name=\"app_bg\">#111714</color>"));
        assertTrue(colors.contains("<color name=\"icon_mint\">#79C99D</color>"));
        assertTrue(colors.contains("<color name=\"search_bar_bg\">#1C2921</color>"));
        assertTrue(colors.contains("<color name=\"search_bar_border\">#34463A</color>"));
        assertTrue(colors.contains("<color name=\"app_text_primary\">#F3F5F3</color>"));
        assertTrue(colors.contains("<color name=\"app_text_secondary\">#A5AEA7</color>"));

        assertTrue(row.contains("android:layout_height=\"56dp\""));
        assertTrue(row.contains("@+id/search_result_title"));
        assertTrue(row.contains("app:tint=\"@color/icon_mint\""));
        assertTrue(row.contains("android:tag=\"ui_icon\""));
    }

    @Test
    public void backAndDrawerCoexistWithGlobalSearch() throws Exception {
        String main = read("java/com/yadaventerprise/phoneserver/ui/main/MainActivity.java");
        String home = read("java/com/yadaventerprise/phoneserver/ui/main/HomeFragment.java");
        String ui = read("java/com/yadaventerprise/phoneserver/ui/main/GlobalSearchUi.java");

        assertTrue(main.contains("handleBackPressed()"));
        assertTrue(main.contains("openDrawerDestination(int itemId)"));
        assertTrue(main.contains("dismissHomeSearch()"));
        assertTrue(home.contains("new GlobalSearchUi(view, requireActivity())"));
        assertTrue(ui.contains("GlobalSearch.filter(entries, query)"));
        assertTrue(ui.contains("setText(\"\")"));
        assertTrue(ui.contains("IME_ACTION_SEARCH"));
    }

    private static String read(String relative) throws IOException {
        return new String(Files.readAllBytes(projectDir().resolve("app/src/main").resolve(relative)), "UTF-8");
    }

    private static Path projectDir() {
        Path start = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("app/src/main/AndroidManifest.xml"))) return dir;
        }
        return start;
    }
}
