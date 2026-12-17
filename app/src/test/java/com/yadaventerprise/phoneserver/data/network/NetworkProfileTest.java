package com.yadaventerprise.phoneserver.data.network;

import static org.junit.Assert.*;

import org.junit.Test;

public class NetworkProfileTest {

    @Test
    public void presetsHaveExpectedSafetyDefaults() {
        NetworkProfile lan = NetworkProfile.preset(NetworkProfile.TYPE_LAN);
        assertFalse(lan.remoteSettings.enabled);
        assertFalse(lan.httpsConfig.enabled);
        assertFalse(lan.allowRemoteFileAccess);
        assertNull(lan.validate());

        NetworkProfile remote = NetworkProfile.preset(NetworkProfile.TYPE_REMOTE);
        assertTrue(remote.remoteSettings.enabled);
        assertTrue(remote.remoteSettings.requireHttps);
        assertTrue(remote.httpsConfig.enabled);
        assertFalse(remote.allowRemoteFileAccess);
        assertNull(remote.validate());
    }

    @Test
    public void rejectsUnsafeRemoteConfig() {
        NetworkProfile p = NetworkProfile.preset(NetworkProfile.TYPE_CUSTOM);
        p.name = "Bad";
        p.remoteSettings.enabled = true;
        p.remoteSettings.requireHttps = false;
        p.httpsConfig.enabled = true;
        assertNotNull(p.validate());

        NetworkProfile p2 = NetworkProfile.preset(NetworkProfile.TYPE_CUSTOM);
        p2.name = "Bad2";
        p2.remoteSettings.enabled = true;
        p2.remoteSettings.requireHttps = true;
        p2.httpsConfig.enabled = false;
        assertNotNull(p2.validate());
    }
}
