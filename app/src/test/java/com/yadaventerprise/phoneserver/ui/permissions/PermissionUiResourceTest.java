package com.yadaventerprise.phoneserver.ui.permissions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.stream.Stream;
import org.junit.Test;

/** Pure-JVM verification of the permission onboarding UI, tokens and consolidation. */
public class PermissionUiResourceTest {

    @Test
    public void firstLaunchDialogMatchesDarkCharcoalAndMintSpec() throws Exception {
        String layout = read("res/layout/dialog_permission_setup.xml");
        String colors = read("res/values/colors.xml");
        String themes = read("res/values/themes.xml");
        String dimens = read("res/values/dimens.xml");
        String drawable = read("res/drawable/bg_permission_dialog.xml");

        assertTrue(layout.contains("Permissions Required"));
        assertTrue(layout.contains("Configure Permissions"));
        assertTrue(layout.contains("Later"));
        assertTrue(layout.contains("@drawable/bg_permission_dialog"));
        assertTrue(layout.contains("@color/app_text_primary"));
        assertTrue(layout.contains("@color/app_text_secondary"));
        assertTrue(layout.contains("android:textStyle=\"bold\""));
        assertTrue(layout.contains("@+id/permission_dialog_rows"));
        assertTrue(colors.contains("<color name=\"permission_dialog_bg\">#1B211D</color>"));
        assertTrue(colors.contains("<color name=\"icon_mint\">#79C99D</color>"));
        assertTrue(themes.contains("Theme.PhoneServer.PermissionDialog"));
        assertTrue(dimens.contains("permission_dialog_radius"));
        assertTrue(drawable.contains("@color/permission_dialog_bg"));
        assertTrue(drawable.contains("@color/app_divider"));
    }

    @Test
    public void settingsOpensDedicatedPermissionRequiredSubpageWithoutDetails() throws Exception {
        String manifest = read("AndroidManifest.xml");
        String settings = read("res/layout/fragment_settings.xml");
        String settingsJava = read("java/com/yadaventerprise/phoneserver/ui/main/SettingsFragment.java");

        assertTrue(manifest.contains("com.yadaventerprise.phoneserver.ui.permissions.PermissionSetupActivity"));
        assertTrue(manifest.contains("com.yadaventerprise.phoneserver.ui.permissions.PermissionRequiredActivity"));
        assertTrue(manifest.contains("android:foregroundServiceType=\"dataSync\""));
        assertTrue(settings.contains("Permission Manager"));
        assertTrue(settings.contains("@+id/row_permission_manager"));
        assertTrue(settingsJava.contains("PermissionRequiredActivity.class"));
        assertFalse(settings.contains("Check Permissions Again"));
        assertFalse(settings.contains("@+id/permission_manager_rows"));
        assertFalse(settings.contains("@+id/permission_last_checked"));
        assertFalse(settings.contains("@+id/button_open_permission_setup"));
    }

    @Test
    public void permissionRequiredPageUsesDarkThemeAndMinimalCleanList() throws Exception {
        String page = read("res/layout/activity_permission_required.xml");
        String row = read("res/layout/item_permission_toggle_row.xml");
        String colors = read("res/values/colors.xml");

        assertTrue(page.contains("@+id/back_button"));
        assertTrue(page.contains("Permission Required"));
        assertTrue(page.contains("@color/app_bg"));
        assertTrue(page.contains("@drawable/bg_home_card"));
        assertTrue(page.contains("@color/app_divider"));
        assertTrue(page.contains("@+id/permission_rows"));

        assertTrue(row.contains("@+id/permission_icon"));
        assertTrue(row.contains("@+id/permission_name"));
        assertTrue(row.contains("@+id/permission_switch"));
        assertTrue(row.contains("@+id/permission_status"));
        assertTrue(row.contains("android:layout_height=\"68dp\""));
        assertTrue(row.contains("@color/app_text_primary"));
        assertTrue(row.contains("@color/app_text_secondary"));
        assertTrue(row.contains("@drawable/bg_home_icon_circle"));
        assertTrue(row.contains("@drawable/switch_track"));
        assertTrue(colors.contains("<color name=\"app_bg\">#111714</color>"));
        assertTrue(colors.contains("<color name=\"app_card\">#171E19</color>"));
        assertTrue(colors.contains("<color name=\"icon_container\">#1C3529</color>"));
        assertTrue(colors.contains("<color name=\"icon_mint\">#79C99D</color>"));
        assertTrue(colors.contains("<color name=\"app_text_primary\">#F3F5F3</color>"));
        assertTrue(colors.contains("<color name=\"app_text_secondary\">#A5AEA7</color>"));
        assertTrue(colors.contains("<color name=\"app_divider\">#303A33</color>"));

        // No long descriptions, feature explanations, badges or timestamps.
        assertFalse(row.contains("description"));
        assertFalse(row.contains("feature"));
        assertFalse(row.contains("Last checked"));
        assertFalse(row.contains("status_pill"));
    }

    @Test
    public void permissionSwitchesReflectLiveOsStateAndNeverFakeRevocation() throws Exception {
        String source = read("java/com/yadaventerprise/phoneserver/ui/permissions/PermissionRequiredActivity.java");
        assertTrue(source.contains("PermissionChecker.recheck(this)"));
        assertTrue(source.contains("PermissionChecker.isGranted(this, item)"));
        assertTrue(source.contains("PermissionSettingsIntents.forItem(this, item.id())"));
        assertTrue(source.contains("PermissionChecker.showRationale(this, item)"));
        assertTrue(source.contains("registerForActivityResult"));
        assertTrue(source.contains("onResume()"));
        assertTrue(source.contains("Android doesn't allow apps to revoke their own permissions"));
        assertFalse(source.contains("requestPermissions("));
        assertFalse(source.contains("ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"));
        // Non-actionable entries get a non-interactive status label, never a switch.
        assertTrue(source.contains("toggle.setVisibility(View.GONE)"));
        assertTrue(source.contains("status.setVisibility(View.VISIBLE)"));
    }

    @Test
    public void allRuntimeRequestsGoThroughTheCentralActivityResultFlow() throws Exception {
        Path javaRoot = projectDir().resolve("app/src/main/java");
        int scatteredRequests = 0;
        try (Stream<Path> files = Files.walk(javaRoot)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                String source = new String(Files.readAllBytes(file), "UTF-8");
                if (source.contains("ActivityCompat.requestPermissions")
                        || source.contains("requestPermissions(")) {
                    scatteredRequests++;
                }
            }
        }
        assertEquals("no legacy requestPermissions calls may remain", 0, scatteredRequests);

        String setup = read("java/com/yadaventerprise/phoneserver/ui/permissions/PermissionSetupActivity.java");
        assertTrue(setup.contains("registerForActivityResult"));
        assertTrue(setup.contains("ActivityResultContracts.RequestPermission"));
        assertTrue(setup.contains("onResume()"));
        assertFalse(setup.contains("ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"));
    }

    @Test
    public void onboardingAndPermissionRowsUseTaggedMintIcons() throws Exception {
        for (String name : new String[]{"item_permission_setup_row.xml",
                "activity_permission_required.xml", "item_permission_toggle_row.xml",
                "activity_permission_setup.xml"}) {
            String xml = read("res/layout/" + name);
            assertTrue(name, xml.contains("app:tint=\"@color/icon_mint\""));
            assertTrue(name, xml.contains("android:tag=\"ui_icon\""));
        }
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
