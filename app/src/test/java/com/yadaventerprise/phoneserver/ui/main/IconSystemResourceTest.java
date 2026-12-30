package com.yadaventerprise.phoneserver.ui.main;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Pure-JVM verification of the global mint icon system across resources. */
public class IconSystemResourceTest {

    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    private static final Set<String> STATUS_ICONS = new HashSet<>();
    private static final Set<String> LAUNCHER_ICONS = new HashSet<>();
    private static final Pattern ICON_VIEW = Pattern.compile(
            "<(ImageButton|ImageView)\\b[^>]*?/>", Pattern.DOTALL);
    private static final Pattern HEX_COLOR = Pattern.compile("#[0-9A-Fa-f]{6,8}");

    static {
        STATUS_ICONS.add("ic_check_circle");
        STATUS_ICONS.add("ic_minus_circle");
        LAUNCHER_ICONS.add("ic_launcher_background");
        LAUNCHER_ICONS.add("ic_launcher_foreground");
    }

    @Test
    public void everyStandardUiIconUsesTheCentralMintTokenAndUniformOutline() throws Exception {
        Path drawable = resDir().resolve("drawable");
        int checked = 0;
        try (Stream<Path> files = Files.list(drawable)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.getFileName().toString().startsWith("ic_"))
                    .sorted()::iterator) {
                String name = file.getFileName().toString().replace(".xml", "");
                if (STATUS_ICONS.contains(name) || LAUNCHER_ICONS.contains(name)) continue;
                String xml = new String(Files.readAllBytes(file), "UTF-8");
                assertFalse("hardcoded colour in " + name, HEX_COLOR.matcher(xml).find());
                assertTrue("missing mint token in " + name, xml.contains("android:strokeColor=\"@color/icon_mint\"")
                        || xml.contains("android:fillColor=\"@color/icon_mint\""));
                assertTrue("non-standard vector size in " + name,
                        xml.contains("android:width=\"@dimen/icon_size_standard\"")
                                && xml.contains("android:height=\"@dimen/icon_size_standard\""));
                assertTrue("non-24 viewport in " + name,
                        xml.contains("android:viewportWidth=\"24\"") && xml.contains("android:viewportHeight=\"24\""));
                Matcher sw = Pattern.compile("android:strokeWidth=\"([^\"]+)\"").matcher(xml);
                while (sw.find()) {
                    assertEquals("stroke width in " + name, "2", sw.group(1));
                }
                checked++;
            }
        }
        assertEquals(53, checked);
    }

    @Test
    public void statusIconsKeepTheirSemanticColours() throws Exception {
        String granted = new String(Files.readAllBytes(resDir().resolve("drawable/ic_check_circle.xml")), "UTF-8");
        String denied = new String(Files.readAllBytes(resDir().resolve("drawable/ic_minus_circle.xml")), "UTF-8");
        assertTrue(granted.contains("#2E7D32"));
        assertTrue(denied.contains("#C5CAC5"));
        assertFalse(granted.contains("@color/icon_mint"));
        assertFalse(denied.contains("@color/icon_mint"));
    }

    @Test
    public void allLayoutUiIconsAreMintTintedAndTaggedWithoutRecolouringBitmaps() throws Exception {
        int icons = 0;
        try (Stream<Path> layoutFiles = Files.walk(resDir().resolve("layout"))) {
            for (Path file : (Iterable<Path>) layoutFiles.filter(Files::isRegularFile).sorted()::iterator) {
                String xml = new String(Files.readAllBytes(file), "UTF-8");
                assertFalse("italic styling in " + file.getFileName(), xml.contains("textStyle=\"italic\""));
                Matcher m = ICON_VIEW.matcher(xml);
                while (m.find()) {
                    String tag = m.group(0);
                    String src = attr(tag, "src");
                    if (src == null || !src.startsWith("@drawable/ic_")) continue;
                    String icon = src.substring("@drawable/".length());
                    if (STATUS_ICONS.contains(icon)) continue;
                    if (tag.contains("widget_status_icon")) continue; // runtime presence drawable
                    assertTrue("missing mint tint in " + file.getFileName() + " (" + icon + ")",
                            tag.contains("app:tint=\"@color/icon_mint\"")
                                    || (tag.contains("nav_item_icon")
                                            && tag.contains("app:tint=\"@color/drawer_item_icon_tint\"")));
                    assertTrue("missing ui_icon tag in " + file.getFileName() + " (" + icon + ")",
                            tag.contains("android:tag=\"ui_icon\""));
                    icons++;
                }
                // QR codes, photos and graph bitmaps must never be tagged as UI icons.
                Matcher bitmap = Pattern.compile("<ImageView\\b[^>]*?/>", Pattern.DOTALL).matcher(xml);
                while (bitmap.find()) {
                    String tag = bitmap.group(0);
                    if (tag.contains("qr_image") || tag.contains("image_view")
                            || tag.contains("pdf_page_image") || tag.contains("widget_ram_graph")
                            || tag.contains("widget_traffic_graph")) {
                        assertFalse("bitmap tagged as icon in " + file.getFileName(),
                                tag.contains("android:tag=\"ui_icon\"") || tag.contains("app:tint="));
                    }
                }
            }
        }
        assertTrue("expected all UI icon views", icons >= 320);
    }

    @Test
    public void themesProvideCentralControlNormalTintAndSizeTokens() throws Exception {
        String day = new String(Files.readAllBytes(resDir().resolve("values/themes.xml")), "UTF-8");
        String night = new String(Files.readAllBytes(resDir().resolve("values-night/themes.xml")), "UTF-8");
        String styles = new String(Files.readAllBytes(resDir().resolve("values/styles.xml")), "UTF-8");
        String dimens = new String(Files.readAllBytes(resDir().resolve("values/dimens.xml")), "UTF-8");
        // Base theme, Home theme and the permission onboarding dialog theme.
        assertEquals(3, count(day, "<item name=\"colorControlNormal\">@color/icon_mint</item>"));
        assertTrue(night.contains("<item name=\"colorControlNormal\">@color/icon_mint</item>"));
        assertTrue(styles.contains("<item name=\"colorControlNormal\">@color/icon_mint</item>"));
        assertTrue(dimens.contains("<dimen name=\"icon_size_standard\">24dp</dimen>"));
        assertTrue(dimens.contains("<dimen name=\"icon_size_feature\">28dp</dimen>"));
        assertTrue(dimens.contains("<dimen name=\"icon_container_size\">40dp</dimen>"));
    }

    @Test
    public void dayAndNightShareOneDarkForestPalette() throws Exception {
        String day = new String(Files.readAllBytes(resDir().resolve("values/colors.xml")), "UTF-8");
        String night = new String(Files.readAllBytes(resDir().resolve("values-night/colors.xml")), "UTF-8");
        for (String legacy : new String[]{"home_bg", "home_surface", "home_border", "home_accent",
                "home_accent_light", "home_text_primary", "home_text_secondary", "home_divider",
                "bg_dark", "surface", "surface_2", "accent", "text_primary", "text_secondary"}) {
            assertTrue("day legacy alias " + legacy,
                    day.contains("<color name=\"" + legacy + "\">@color/"));
            assertTrue("night legacy alias " + legacy,
                    night.contains("<color name=\"" + legacy + "\">@color/"));
        }
        assertTrue(day.contains("<color name=\"icon_mint\">#79C99D</color>"));
        assertTrue(day.contains("<color name=\"icon_container\">#1C3529</color>"));
        assertTrue(day.contains("<color name=\"app_bg\">#111714</color>"));
        assertTrue(day.contains("<color name=\"app_card\">#171E19</color>"));
        assertTrue(day.contains("<color name=\"app_text_primary\">#F3F5F3</color>"));
        assertTrue(day.contains("<color name=\"app_text_secondary\">#A5AEA7</color>"));
        assertTrue(day.contains("<color name=\"app_divider\">#303A33</color>"));
        assertTrue(day.contains("<color name=\"nav_active_bg\">#263D31</color>"));
        assertTrue(day.contains("<color name=\"online_green\">#2ECC71</color>"));
        assertTrue(day.contains("<color name=\"offline_red\">#FF5252</color>"));
        assertTrue(day.contains("<color name=\"status_amber\">#F2B544</color>"));
    }

    @Test
    public void menuResourcesReferenceExistingStandardIconDrawables() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document doc = factory.newDocumentBuilder().parse(
                Files.newInputStream(resDir().resolve("menu/nav_drawer_menu.xml")));
        NodeList items = doc.getDocumentElement().getElementsByTagName("item");
        assertEquals(28, items.getLength());
        List<String> icons = new ArrayList<>();
        for (int i = 0; i < items.getLength(); i++) {
            icons.add(((Element) items.item(i)).getAttributeNS(ANDROID_NS, "icon"));
        }
        assertTrue(icons.stream().allMatch(icon -> icon.startsWith("@drawable/ic_")));
        assertTrue(icons.stream().noneMatch(icon -> STATUS_ICONS.contains(icon.replace("@drawable/", ""))));
    }

    private static String attr(String tag, String name) {
        Matcher m = Pattern.compile("android:" + name + "=\"([^\"]*)\"").matcher(tag);
        return m.find() ? m.group(1) : null;
    }

    private static int count(String haystack, String needle) {
        int n = 0;
        for (int at = haystack.indexOf(needle); at >= 0; at = haystack.indexOf(needle, at + needle.length())) n++;
        return n;
    }

    private static Path resDir() {
        Path start = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            Path candidate = dir.resolve("app/src/main/res");
            if (Files.isDirectory(candidate.resolve("drawable"))) return candidate;
        }
        return start.resolve("src/main/res");
    }
}
