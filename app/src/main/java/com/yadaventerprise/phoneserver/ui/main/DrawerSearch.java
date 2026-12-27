package com.yadaventerprise.phoneserver.ui.main;

import com.yadaventerprise.phoneserver.R;

import java.util.Locale;

/**
 * Search helpers for the main navigation drawer.
 *
 * <p>Kept separate from {@link MainActivity} so the matching rules can be
 * verified without booting the Android UI.</p>
 */
final class DrawerSearch {

    private DrawerSearch() {
    }

    static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.US);
    }

    static boolean matches(String query, CharSequence title, String aliases) {
        String needle = normalize(query);
        if (needle.isEmpty()) return true;

        String haystack = normalize(title == null ? "" : title.toString()) + " " + normalize(aliases);
        for (String token : needle.split("\\s+")) {
            if (!haystack.contains(token)) return false;
        }
        return true;
    }

    static String aliasesFor(int itemId) {
        if (itemId == R.id.nav_drawer_home) return "start overview main";
        if (itemId == R.id.nav_drawer_dashboard) return "overview stats status";
        if (itemId == R.id.nav_drawer_qr) return "qr access scanner scan camera";
        if (itemId == R.id.nav_drawer_chat) return "ai chat conversation assistant";
        if (itemId == R.id.nav_drawer_ai) return "ai assistant bot";
        if (itemId == R.id.nav_drawer_settings) return "server settings preferences config";
        if (itemId == R.id.nav_drawer_security) return "security center protection shield";
        if (itemId == R.id.nav_drawer_advanced_security) return "advanced security center mfa totp biometric sessions trust audit zero trust";
        if (itemId == R.id.nav_drawer_system) return "system management logs device";
        if (itemId == R.id.nav_drawer_watchdog) return "watchdog health monitor recovery restart uptime failures heartbeat";
        if (itemId == R.id.nav_drawer_processes) return "process manager processes tasks cpu memory workers services running queued";
        if (itemId == R.id.nav_drawer_resources) return "resource monitor cpu ram memory storage battery temperature network traffic charts history usage";
        if (itemId == R.id.nav_drawer_developer) return "developer platform extensions code";
        if (itemId == R.id.nav_drawer_advanced_networking) return "advanced networking overview remote access addresses listeners";
        if (itemId == R.id.nav_drawer_network_tailscale) return "network tailscale public link remote access https website sharing create public url";
        if (itemId == R.id.nav_drawer_github_hosting) return "github hosting deploy repository import build runtime website git";
        if (itemId == R.id.nav_drawer_remote) return "remote management control devices";
        if (itemId == R.id.nav_drawer_files) return "files file manager storage browse";
        if (itemId == R.id.nav_drawer_sharing) return "file sharing links share";
        if (itemId == R.id.nav_drawer_servers) return "remote servers connections hosts";
        if (itemId == R.id.nav_drawer_projects) return "projects database storage";
        if (itemId == R.id.nav_drawer_api) return "api endpoints editor http routes";
        if (itemId == R.id.nav_drawer_api_docs) return "api docs documentation openapi swagger";
        if (itemId == R.id.nav_drawer_website) return "website editor site pages web";
        if (itemId == R.id.nav_drawer_ads) return "ad network ads monetization";
        if (itemId == R.id.nav_drawer_mail) return "mail email inbox";
        if (itemId == R.id.nav_drawer_dev_docs) return "developer docs documentation guide";
        if (itemId == R.id.nav_drawer_account) return "account settings profile user";
        if (itemId == R.id.nav_drawer_modules) {
            return "modules photo backup download manager notifications hub status page "
                    + "automation rules website hosting media server playlists streaming "
                    + "notes server note history password vault secrets clipboard sync copy paste qr manager qr code database browser saved query schema browser";
        }
        return "";
    }
}
