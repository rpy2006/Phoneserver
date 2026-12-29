package com.yadaventerprise.phoneserver.ui.main;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Pure-JVM check of the drawer menu resource, runnable on hosts without Robolectric SQLite. */
public class NavDrawerMenuResourceTest {

    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

    @Test
    public void menuKeepsEveryDestinationInItsGroupWithOutlineIcons() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document doc = factory.newDocumentBuilder().parse(Files.newInputStream(menuPath()));
        NodeList groups = doc.getDocumentElement().getElementsByTagName("group");
        assertEquals(8, groups.getLength());

        Map<String, List<String>> byGroup = new HashMap<>();
        Set<String> allIds = new HashSet<>();
        for (int g = 0; g < groups.getLength(); g++) {
            Element group = (Element) groups.item(g);
            String groupId = group.getAttributeNS(ANDROID_NS, "id");
            assertFalse("empty group id", groupId.isEmpty());
            List<String> items = new ArrayList<>();
            NodeList children = group.getElementsByTagName("item");
            for (int i = 0; i < children.getLength(); i++) {
                Element item = (Element) children.item(i);
                String id = item.getAttributeNS(ANDROID_NS, "id");
                String title = item.getAttributeNS(ANDROID_NS, "title");
                String icon = item.getAttributeNS(ANDROID_NS, "icon");
                assertFalse("empty item id", id.isEmpty());
                assertTrue("duplicate destination " + id, allIds.add(id));
                assertFalse("empty title for " + id, title.isEmpty());
                assertTrue("missing icon for " + id, icon.startsWith("@drawable/"));
                assertTrue("missing drawable file " + icon,
                        Files.exists(drawablePath(icon.substring("@drawable/".length()))));
                items.add(id.replace("@+id/", "") + ":" + title);
            }
            byGroup.put(groupId, items);
        }

        assertEquals(28, allIds.size());
        assertEquals(Arrays.asList(
                "nav_drawer_home:Home",
                "nav_drawer_dashboard:Dashboard",
                "nav_drawer_qr:QR Access",
                "nav_drawer_ai:AI Assistant"), byGroup.get("@+id/group_drawer_main"));
        assertEquals(Arrays.asList(
                "nav_drawer_settings:Server Settings",
                "nav_drawer_security:Security Center",
                "nav_drawer_advanced_security:Advanced Security Center"),
                byGroup.get("@+id/group_drawer_server"));
        assertEquals(Arrays.asList(
                "nav_drawer_modules:Modules",
                "nav_drawer_system:System Management",
                "nav_drawer_watchdog:Server Watchdog",
                "nav_drawer_processes:Process Manager",
                "nav_drawer_resources:Resource Monitor"),
                byGroup.get("@+id/group_drawer_management"));
        assertEquals(Arrays.asList(
                "nav_drawer_developer:Developer Platform",
                "nav_drawer_advanced_networking:Advanced Networking"),
                byGroup.get("@+id/group_drawer_dev_network"));
    }

    private static Path resDir() {
        Path start = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            Path candidate = dir.resolve("app/src/main/res");
            if (Files.isDirectory(candidate.resolve("menu"))) return candidate;
        }
        return start.resolve("src/main/res");
    }

    private static Path menuPath() {
        return resDir().resolve("menu/nav_drawer_menu.xml");
    }

    private static Path drawablePath(String name) {
        return resDir().resolve("drawable").resolve(name + ".xml");
    }
}
