package com.yadaventerprise.phoneserver.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.net.InetAddress;
import org.junit.Test;

public class NetworkUtilsTest {

    @Test
    public void classifiesCommonAddressRanges() throws Exception {
        assertEquals(NetworkUtils.KIND_LOOPBACK,
                NetworkUtils.classify(InetAddress.getByName("127.0.0.1")));
        assertEquals(NetworkUtils.KIND_PRIVATE,
                NetworkUtils.classify(InetAddress.getByName("10.0.0.4")));
        assertEquals(NetworkUtils.KIND_PRIVATE,
                NetworkUtils.classify(InetAddress.getByName("172.16.5.6")));
        assertEquals(NetworkUtils.KIND_PUBLIC,
                NetworkUtils.classify(InetAddress.getByName("172.32.0.1")));
        assertEquals(NetworkUtils.KIND_PRIVATE,
                NetworkUtils.classify(InetAddress.getByName("192.168.1.20")));
        assertEquals(NetworkUtils.KIND_LINK_LOCAL,
                NetworkUtils.classify(InetAddress.getByName("169.254.1.1")));
        assertEquals(NetworkUtils.KIND_PRIVATE,
                NetworkUtils.classify(InetAddress.getByName("fd00::1")));
        assertEquals(NetworkUtils.KIND_LINK_LOCAL,
                NetworkUtils.classify(InetAddress.getByName("fe80::1")));
        assertEquals(NetworkUtils.KIND_PUBLIC,
                NetworkUtils.classify(InetAddress.getByName("2606:4700::1111")));
    }

    @Test
    public void acceptsOnlyReachableLanIpv4Addresses() {
        assertTrue(NetworkUtils.isReachableLanAddress("192.168.1.8"));
        assertTrue(NetworkUtils.isReachableLanAddress("10.0.0.4"));
        assertTrue(NetworkUtils.isReachableLanAddress("172.16.5.6"));

        assertFalse(NetworkUtils.isReachableLanAddress(null));
        assertFalse(NetworkUtils.isReachableLanAddress(""));
        assertFalse(NetworkUtils.isReachableLanAddress("0.0.0.0"));
        assertFalse(NetworkUtils.isReachableLanAddress("127.0.0.1"));
        assertFalse(NetworkUtils.isReachableLanAddress("169.254.1.1"));
        assertFalse(NetworkUtils.isReachableLanAddress("224.0.0.1"));
        assertFalse(NetworkUtils.isReachableLanAddress("localhost"));
        assertFalse(NetworkUtils.isReachableLanAddress("::1"));
    }
}
