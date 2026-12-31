package com.yadaventerprise.phoneserver.ui.main;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/** Pure-JVM verification of the Dashboard, QR Access and Server Settings toolbar actions. */
public class ToolbarActionsResourceTest {

    @Test
    public void dashboardRefreshIconUsesRealPollingWithSpinGuardAndErrorFeedback() throws Exception {
        String layout = read("res/layout/fragment_dashboard.xml");
        String java = read("java/com/yadaventerprise/phoneserver/ui/dashboard/DashboardFragment.java");
        String strings = read("res/values/strings.xml");
        String icon = read("res/drawable/ic_refresh.xml");

        assertTrue(layout.contains("@+id/refresh_button"));
        assertTrue(layout.contains("@dimen/touch_target_standard"));
        assertTrue(layout.contains("@dimen/icon_toolbar_padding"));
        assertTrue(layout.contains("@drawable/ic_refresh"));
        assertTrue(layout.contains("@string/dashboard_refresh"));
        assertTrue(layout.contains("app:tint=\"@color/icon_mint\""));
        assertTrue(layout.contains("android:tag=\"ui_icon\""));
        assertTrue(strings.contains("<string name=\"dashboard_refresh\">Refresh dashboard</string>"));
        assertTrue(icon.contains("@color/icon_mint"));
        assertTrue(icon.contains("@dimen/icon_size_standard"));

        assertTrue(java.contains("refreshButton.setOnClickListener(v -> refreshManually())"));
        assertTrue(java.contains("ObjectAnimator.ofFloat(refreshButton, \"rotation\", 0f, 360f)"));
        assertTrue(java.contains("ValueAnimator.INFINITE"));
        assertTrue(java.contains("stopRefreshAnimation()"));
        assertTrue(java.contains("if (manualRefreshActive)"));
        assertTrue(java.contains("\"Refresh already in progress\""));
        assertTrue(java.contains("\"Dashboard refreshed\""));
        assertTrue(java.contains("\"Could not refresh \""));
        assertTrue(java.contains("describeRefreshError(e)"));
        assertTrue(java.contains("handler.removeCallbacksAndMessages(null)"));

        String manualRefresh = between(java, "private void refreshManually()", "private void startRefreshAnimation()");
        assertTrue(manualRefresh.contains("pollLocal(holder)"));
        assertTrue(manualRefresh.contains("pollRemote(holder, error ->"));
        assertFalse("manual refresh must not restart the server", manualRefresh.contains("RequestResult"));
        assertFalse("manual refresh must not start the server", manualRefresh.contains("startServer"));

        // Real data sources are read by the polling methods.
        assertTrue(java.contains("ServerService.isServerRunning()"));
        assertTrue(java.contains("ServerStats.get()"));
        assertTrue(java.contains("DeviceStats.getRamUsedPercent"));
        assertTrue(java.contains("DeviceStats.getAppCpuPercent"));
        assertTrue(java.contains("DiagnosticsCenter.collectStatus(context)"));
        assertTrue(java.contains("RemoteApiClient.getStats(profile)"));
        assertTrue(java.contains("stats.getClients()"));
        assertTrue(java.contains("stats.getTopEndpoints(10)"));
        assertTrue(java.contains("stats.getRecentActivity()"));
    }

    @Test
    public void qrQuickActionsExposeOnlyAvailableRealActionsAndGuardOfflineState() throws Exception {
        String layout = read("res/layout/fragment_qr.xml");
        String java = read("java/com/yadaventerprise/phoneserver/ui/qr/QrFragment.java");
        String strings = read("res/values/strings.xml");

        assertTrue(layout.contains("@+id/overflow_button"));
        assertTrue(layout.contains("@string/qr_quick_actions"));
        assertTrue(layout.contains("@+id/history_button"));
        assertTrue(layout.contains("@string/qr_access_history"));
        Matcher button = Pattern.compile("<ImageButton\\b[^>]*?/>", Pattern.DOTALL).matcher(layout);
        int checkedButtons = 0;
        while (button.find()) {
            String tag = button.group();
            if (!tag.contains("R.id.") && (tag.contains("@+id/history_button") || tag.contains("@+id/overflow_button"))) {
                assertTrue("toolbar button must have a 48dp touch target",
                        tag.contains("@dimen/touch_target_standard"));
                assertTrue("toolbar button must have 24dp icon padding",
                        tag.contains("@dimen/icon_toolbar_padding"));
                assertTrue("toolbar button must have a content description",
                        tag.contains("android:contentDescription=\"@string/"));
                checkedButtons++;
            }
        }
        assertTrue("expected both QR toolbar buttons", checkedButtons == 2);
        assertTrue(strings.contains("<string name=\"qr_quick_actions\">QR quick actions</string>"));
        assertTrue(strings.contains("<string name=\"qr_access_history\">QR access history</string>"));

        assertTrue(java.contains("view.findViewById(R.id.overflow_button).setOnClickListener(this::showQuickActions)"));
        assertTrue(java.contains("new PopupMenu(context, anchor, Gravity.END)"));
        assertTrue(java.contains("dismissQuickActions()"));
        for (String action : new String[]{
                "Generate QR code", "Copy access URL", "Share access URL",
                "Save QR code", "View QR access history", "Regenerate QR code"}) {
            assertTrue("missing quick action: " + action, java.contains("\"" + action + "\""));
        }
        assertTrue(java.contains("ServerService.isServerRunning() && currentServerUrl != null"));
        assertTrue(java.contains("\"Server offline - start the server to generate or share a QR code\""));
        assertTrue(java.contains("ClipboardManager"));
        assertTrue(java.contains("ClipData.newPlainText(\"PhoneServer access URL\", currentServerUrl)"));
        assertTrue(java.contains("Intent.ACTION_SEND"));
        assertTrue(java.contains("Intent.EXTRA_TEXT, \"Connect to my PhoneServer: \" + currentServerUrl"));
        assertTrue(java.contains("saveQr()"));
        assertTrue(java.contains("view.findViewById(R.id.history_button).setOnClickListener(v -> scrollToRecentScans())"));
        assertTrue(java.contains("startActivity(new Intent(context, ShareAccessHistoryActivity.class))"));
        assertTrue(java.contains("PairingStore.get(getContext()).create"));
        assertTrue(java.contains("PairingPayload.build(currentServerUrl"));

        String clipboardAndShare = between(java, "private void copyAccessUrl()", "private void regenerateQr()");
        assertFalse("credentials must never be copied or shared", clipboardAndShare.contains("password"));
        assertFalse("pairing codes must never be copied or shared", clipboardAndShare.contains("currentPairingCode"));
        assertFalse("no placeholder URLs", java.contains("example.com") || java.contains("DEVICE-IP"));
        assertFalse("no fake QR generator", java.contains("FAKE") || java.contains("dummy"));
    }

    @Test
    public void serverSettingsHelpOpensBundledDeveloperDocsActivity() throws Exception {
        String layout = read("res/layout/fragment_settings.xml");
        String java = read("java/com/yadaventerprise/phoneserver/ui/main/SettingsFragment.java");
        String docs = read("java/com/yadaventerprise/phoneserver/ui/docs/DeveloperDocsActivity.java");
        String strings = read("res/values/strings.xml");
        String icon = read("res/drawable/ic_help.xml");

        assertTrue(layout.contains("@+id/help_button"));
        assertTrue(layout.contains("@dimen/touch_target_standard"));
        assertTrue(layout.contains("@dimen/icon_toolbar_padding"));
        assertTrue(layout.contains("@drawable/ic_help"));
        assertTrue(layout.contains("@string/server_settings_help"));
        assertTrue(layout.contains("app:tint=\"@color/icon_mint\""));
        assertTrue(layout.contains("android:tag=\"ui_icon\""));
        assertTrue(strings.contains("<string name=\"server_settings_help\">Open developer documentation</string>"));
        assertTrue(icon.contains("@color/icon_mint"));
        assertTrue(icon.contains("@dimen/icon_size_standard"));

        assertTrue(java.contains("view.findViewById(R.id.help_button).setOnClickListener"));
        assertTrue(java.contains("DeveloperDocsActivity.class"));
        assertTrue(docs.contains("DOCS_BASE = \"file:///android_asset/docs/\""));
        assertTrue(docs.contains("webView.loadUrl(DOCS_INDEX)"));
        assertTrue(docs.contains("shouldOverrideUrlLoading"));
        assertTrue(docs.contains("Intent.ACTION_VIEW"));
        assertTrue(docs.contains("MarkdownRenderer.toHtml(markdown)"));
        assertTrue(docs.contains("\"No app available to open this link\""));
    }

    @Test
    public void bundledDeveloperDocsHaveAllRequiredSectionsAndWorkingNavigation() throws Exception {
        String html = read("assets/docs/index.html");
        File docsDir = projectDir().resolve("app/src/main/assets/docs").toFile();

        String[] sectionIds = {"overview", "getting-started", "configuration", "authentication",
                "endpoints", "remote", "github", "explorer", "openapi"};
        for (String id : sectionIds) {
            assertTrue("missing section #" + id, html.contains("<section id=\"" + id + "\""));
            assertTrue("missing internal nav link to #" + id, html.contains("<a href=\"#" + id + "\""));
        }
        for (String heading : new String[]{"Getting started", "Server configuration",
                "Network and remote access", "API documentation", "Authentication and security",
                "GitHub repository and contributing"}) {
            assertTrue("missing heading: " + heading, html.contains("<h2>" + heading + "</h2>"));
        }
        assertTrue(html.contains("https://github.com/rpy2006/Phoneserver"));
        assertTrue(html.contains("https://rpy2006.github.io/Phoneserver/"));

        // Every internal anchor resolves to an existing section.
        Set<String> ids = new HashSet<>();
        Matcher idMatcher = Pattern.compile("id=\"([^\"]+)\"").matcher(html);
        while (idMatcher.find()) ids.add(idMatcher.group(1));
        Matcher anchorMatcher = Pattern.compile("href=\"#([^\"]+)\"").matcher(html);
        while (anchorMatcher.find()) {
            assertTrue("broken anchor #" + anchorMatcher.group(1), ids.contains(anchorMatcher.group(1)));
        }

        // Every local documentation link points at a bundled file.
        Matcher fileMatcher = Pattern.compile("href=\"([^\"#]+\\.(?:md|json|html|css|js))\"").matcher(html);
        while (fileMatcher.find()) {
            String target = fileMatcher.group(1);
            assertTrue("missing bundled doc: " + target, new File(docsDir, target).isFile());
        }
    }

    private static String between(String text, String start, String end) {
        int a = text.indexOf(start);
        assertTrue("missing start marker: " + start, a >= 0);
        int b = text.indexOf(end, a + start.length());
        assertTrue("missing end marker: " + end, b >= 0);
        return text.substring(a, b);
    }

    private static String read(String relative) throws IOException {
        return new String(Files.readAllBytes(projectDir().resolve("app/src/main").resolve(relative)),
                StandardCharsets.UTF_8);
    }

    private static java.nio.file.Path projectDir() {
        java.nio.file.Path start = new File("").toPath().toAbsolutePath();
        for (java.nio.file.Path dir = start; dir != null; dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve("app/src/main/AndroidManifest.xml"))) return dir;
        }
        return start;
    }
}
