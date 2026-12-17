package com.yadaventerprise.phoneserver.data.network;

import static org.junit.Assert.*;

import org.junit.Test;

public class BandwidthSettingsTest {

    @Test
    public void clampsAndComputesBytesPerSecond() {
        BandwidthSettings s = new BandwidthSettings();
        s.enabled = true;
        s.downloadKbps = 8; // 8 kbps = 1024 bytes/s
        s.uploadKbps = 16;
        assertEquals(1024L, s.downloadBytesPerSecond());
        assertEquals(2048L, s.uploadBytesPerSecond());

        assertEquals(0, BandwidthSettings.clampKbps(-1));
        assertEquals(0, BandwidthSettings.clampKbps(0));
        assertEquals(100, BandwidthSettings.clampKbps(100));
    }

    @Test
    public void disabledMeansUnlimited() {
        BandwidthSettings s = new BandwidthSettings();
        s.enabled = false;
        s.downloadKbps = 1000;
        assertEquals(0L, s.downloadBytesPerSecond());
        assertEquals(0L, s.uploadBytesPerSecond());
    }
}
