package com.yadaventerprise.phoneserver.ui.network;

import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.robolectric.annotation.ConscryptMode;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class AdvancedNetworkingActivityTest {

    @Test
    public void formatsRealStateFromOverviewJson() throws Exception {
        JSONObject json = new JSONObject();
        JSONObject listeners = new JSONObject();
        JSONObject http = new JSONObject();
        http.put("running", true);
        http.put("port", 8080);
        http.put("localUrl", "http://192.168.1.20:8080");
        http.put("remoteFileAccessEnabled", true);
        JSONObject https = new JSONObject();
        https.put("running", true);
        https.put("enabledInConfig", true);
        https.put("port", 8443);
        https.put("localUrl", "https://192.168.1.20:8443");
        https.put("publicUrl", "");
        https.put("certificateAvailable", true);
        https.put("certificateFingerprint", "AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99");
        listeners.put("http", http);
        listeners.put("https", https);
        json.put("listeners", listeners);
        json.put("localAddress", "192.168.1.20");
        json.put("publicAddress", JSONObject.NULL);
        json.put("uptimeMillis", 3661000L);
        JSONArray addresses = new JSONArray();
        JSONObject address = new JSONObject();
        address.put("interface", "wlan0");
        address.put("family", "ipv4");
        address.put("kind", "private");
        address.put("address", "192.168.1.20");
        addresses.put(address);
        json.put("addresses", addresses);
        JSONObject remote = new JSONObject();
        remote.put("enabled", true);
        remote.put("requireHttps", true);
        remote.put("allowPairing", true);
        remote.put("allowRemoteFiles", false);
        remote.put("allowServerControl", false);
        remote.put("sessionTtlMinutes", 720);
        remote.put("safeForPublicUse", true);
        json.put("remoteAccess", remote);

        String overview = AdvancedNetworkingActivity.formatOverview(json);
        assertTrue(overview.contains("HTTP listener: yes"));
        assertTrue(overview.contains("HTTPS listener: active"));
        assertTrue(overview.contains("Uptime: 1h 1m 1s"));

        String addressText = AdvancedNetworkingActivity.formatAddresses(json);
        assertTrue(addressText.contains("Local IPv4: 192.168.1.20"));
        assertTrue(addressText.contains("wlan0"));
        assertTrue(addressText.contains("private"));

        String remoteText = AdvancedNetworkingActivity.formatRemoteAccess(json);
        assertTrue(remoteText.contains("Remote management: yes"));
        assertTrue(remoteText.contains("HTTPS required: yes"));
        assertTrue(remoteText.contains("remote management requires HTTPS")
                || remoteText.contains("Remote management requires HTTPS"));
    }
}
