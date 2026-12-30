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
    public void setupActivityAndManagerAreWiredIntoManifestAndSettings() throws Exception {
        String manifest = read("AndroidManifest.xml");
        String settings = read("res/layout/fragment_settings.xml");
        assertTrue(manifest.contains("com.yadaventerprise.phoneserver.ui.permissions.PermissionSetupActivity"));
        assertTrue(manifest.contains("android:foregroundServiceType=\"dataSync\""));
        assertTrue(settings.contains("Permission Manager"));
        assertTrue(settings.contains("Check Permissions Again"));
        assertTrue(settings.contains("@+id/permission_manager_rows"));
        assertTrue(settings.contains("@+id/permission_last_checked"));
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
    public void onboardingRowsAndManagerRowsUseTaggedMinticons() throws Exception {
        for (String name : new String[]{"item_permission_setup_row.xml",
                "item_permission_manager_row.xml", "activity_permission_setup.xml"}) {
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
