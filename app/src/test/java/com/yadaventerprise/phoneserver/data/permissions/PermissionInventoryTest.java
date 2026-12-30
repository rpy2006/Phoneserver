package com.yadaventerprise.phoneserver.data.permissions;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.permissions.PermissionItem.Kind;
import com.yadaventerprise.phoneserver.data.permissions.PermissionItem.Requirement;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Pure-JVM audit of the permission catalogue against the source AndroidManifest. */
public class PermissionInventoryTest {

    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

    @Test
    public void everyDeclaredRuntimePermissionHasAnAuditedInventoryEntry() throws Exception {
        Set<String> declared = manifestPermissions();
        Set<String> catalogued = new HashSet<>();
        for (int sdk = 24; sdk <= 34; sdk++) {
            for (PermissionItem item : PermissionInventory.itemsForSdk(sdk)) {
                catalogued.addAll(item.runtimePermissions());
            }
        }
        assertEquals("manifest and catalogue must match exactly", declared, catalogued);
        assertTrue(declared.contains("android.permission.INTERNET"));
        assertTrue(declared.contains("android.permission.ACCESS_NETWORK_STATE"));
        assertTrue(declared.contains("android.permission.FOREGROUND_SERVICE"));
        assertTrue(declared.contains("android.permission.FOREGROUND_SERVICE_DATA_SYNC"));
        assertTrue(declared.contains("android.permission.POST_NOTIFICATIONS"));
        assertTrue(declared.contains("android.permission.WAKE_LOCK"));
        assertTrue(declared.contains("android.permission.RECEIVE_BOOT_COMPLETED"));
        assertTrue(declared.contains("android.permission.USE_BIOMETRIC"));
        assertTrue(declared.contains("android.permission.MANAGE_EXTERNAL_STORAGE"));
        assertTrue(declared.contains("android.permission.CAMERA"));
    }

    @Test
    public void noUnusedOrPolicyRestrictedPermissionsAreDeclared() throws Exception {
        Set<String> declared = manifestPermissions();
        for (String forbidden : new String[]{
                "ACCESS_WIFI_STATE", "CHANGE_WIFI_MULTICAST_STATE", "ACCESS_FINE_LOCATION",
                "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION", "READ_CONTACTS",
                "WRITE_CONTACTS", "BLUETOOTH", "BLUETOOTH_CONNECT", "BLUETOOTH_SCAN",
                "RECORD_AUDIO", "READ_SMS", "SEND_SMS", "SYSTEM_ALERT_WINDOW",
                "REQUEST_INSTALL_PACKAGES", "QUERY_ALL_PACKAGES"}) {
            assertFalse("unneeded permission declared: " + forbidden,
                    declared.contains("android.permission." + forbidden));
        }
    }

    @Test
    public void idsAreUniqueAndOptionalFeaturesAreNeverRequired() {
        Set<String> ids = new HashSet<>();
        for (PermissionItem item : PermissionInventory.itemsForSdk(34)) {
            assertTrue("duplicate id " + item.id(), ids.add(item.id()));
            assertNotNull(item.title());
            assertFalse(item.purpose().isEmpty());
            assertFalse(item.feature().isEmpty());
            assertFalse(item.consequence().isEmpty());
            if (item.requirement() == Requirement.OPTIONAL) {
                assertTrue("optional permission cannot block setup: " + item.id(),
                        item.id().equals(PermissionInventory.ID_BATTERY)
                                || item.id().equals(PermissionInventory.ID_ALL_FILES)
                                || item.id().equals(PermissionInventory.ID_LEGACY_STORAGE)
                                || item.id().equals(PermissionInventory.ID_PHOTO_BACKUP)
                                || item.id().equals(PermissionInventory.ID_CAMERA)
                                || item.id().equals("biometric")
                                || item.id().equals("boot"));
            }
        }
    }

    @Test
    public void stepsAreVersionAwareAcrossAndroid11To14() {
        List<PermissionItem> r24 = PermissionInventory.configurableItems(24);
        List<PermissionItem> r29 = PermissionInventory.configurableItems(29);
        List<PermissionItem> r30 = PermissionInventory.configurableItems(30);
        List<PermissionItem> r33 = PermissionInventory.configurableItems(33);
        List<PermissionItem> r34 = PermissionInventory.configurableItems(34);

        assertTrue(ids(r24).contains(PermissionInventory.ID_LEGACY_STORAGE));
        assertFalse(ids(r24).contains(PermissionInventory.ID_ALL_FILES));
        assertFalse(ids(r24).contains(PermissionInventory.ID_NOTIFICATIONS));

        assertTrue(ids(r29).contains(PermissionInventory.ID_LEGACY_STORAGE));
        assertEquals(1, PermissionInventory.findForSdk(PermissionInventory.ID_LEGACY_STORAGE, 29)
                .runtimePermissions().size()); // READ_EXTERNAL_STORAGE only on API 29/30

        assertTrue(ids(r30).contains(PermissionInventory.ID_ALL_FILES));
        assertFalse(ids(r30).contains(PermissionInventory.ID_LEGACY_STORAGE));

        assertTrue(ids(r33).contains(PermissionInventory.ID_NOTIFICATIONS));
        assertTrue(ids(r33).contains(PermissionInventory.ID_PHOTO_BACKUP));
        assertEquals(2, PermissionInventory.findForSdk(PermissionInventory.ID_PHOTO_BACKUP, 33)
                .runtimePermissions().size());
        assertEquals(ids(r33), ids(r34));
        assertEquals(Kind.RUNTIME,
                PermissionInventory.findForSdk(PermissionInventory.ID_NOTIFICATIONS, 34).kind());
    }

    @Test
    public void onlyNotificationsIsRequiredAtRuntime() {
        int required = 0;
        for (PermissionItem item : PermissionInventory.configurableItems(34)) {
            if (item.requirement() == Requirement.REQUIRED) {
                required++;
                assertEquals(PermissionInventory.ID_NOTIFICATIONS, item.id());
            }
        }
        assertEquals(1, required);
    }

    private static List<String> ids(List<PermissionItem> items) {
        java.util.List<String> out = new java.util.ArrayList<>();
        for (PermissionItem item : items) out.add(item.id());
        return out;
    }

    private static Set<String> manifestPermissions() throws IOException {
        Path manifest = projectDir().resolve("app/src/main/AndroidManifest.xml");
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document doc;
        try {
            doc = factory.newDocumentBuilder().parse(Files.newInputStream(manifest));
        } catch (Exception e) {
            throw new IOException("cannot parse " + manifest, e);
        }
        NodeList nodes = doc.getElementsByTagName("uses-permission");
        Set<String> out = new HashSet<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            out.add(((Element) nodes.item(i)).getAttributeNS(ANDROID_NS, "name"));
        }
        return out;
    }

    private static Path projectDir() {
        Path start = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("app/src/main/AndroidManifest.xml"))) return dir;
        }
        return start;
    }
}
