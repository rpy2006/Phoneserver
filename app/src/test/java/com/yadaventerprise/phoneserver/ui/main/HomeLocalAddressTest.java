package com.yadaventerprise.phoneserver.ui.main;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.service.WidgetBrowserIntent;
import org.junit.Test;

/** Pure-JVM verification of the Home Local Server card's dynamic browser URL. */
public class HomeLocalAddressTest {

    @Test
    public void buildsHttpAndHttpsLanUrlsFromLiveConfiguration() {
        assertEquals("http://192.168.1.8:8080",
                HomeFragment.localServerUrl(true, "192.168.1.8", false, 8443));
        assertEquals("https://192.168.1.8:8443",
                HomeFragment.localServerUrl(true, "192.168.1.8", true, 8443));
        assertEquals("https://10.0.0.4:9443",
                HomeFragment.localServerUrl(true, "10.0.0.4", true, 9443));
        assertTrue(WidgetBrowserIntent.isValidHttpUrl(
                HomeFragment.localServerUrl(true, "192.168.1.8", true, 8443)));
    }

    @Test
    public void refusesStoppedServerAndNonReachableAddresses() {
        assertEquals("", HomeFragment.localServerUrl(false, "192.168.1.8", false, 8443));
        assertEquals("", HomeFragment.localServerUrl(false, "192.168.1.8", true, 8443));
        assertEquals("", HomeFragment.localServerUrl(true, null, false, 8443));
        assertEquals("", HomeFragment.localServerUrl(true, "", false, 8443));
        assertEquals("", HomeFragment.localServerUrl(true, "0.0.0.0", false, 8443));
        assertEquals("", HomeFragment.localServerUrl(true, "127.0.0.1", false, 8443));
        assertEquals("", HomeFragment.localServerUrl(true, "169.254.1.1", false, 8443));
        assertEquals("", HomeFragment.localServerUrl(true, "localhost", false, 8443));
    }
}
