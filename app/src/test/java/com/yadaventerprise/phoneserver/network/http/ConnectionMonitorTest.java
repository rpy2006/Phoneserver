package com.yadaventerprise.phoneserver.network.http;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class ConnectionMonitorTest {

    @Before
    public void resetMonitor() {
        ConnectionMonitor.reset();
    }

    @After
    public void clearMonitor() {
        ConnectionMonitor.reset();
    }

    @Test
    public void tracksActiveAndCompletedConnectionsWithoutRetainingQuerySecrets() {
        ConnectionRecord record = ConnectionMonitor.begin("192.168.1.20");
        assertEquals(1, ConnectionMonitor.getActiveCount());

        ConnectionMonitor.update(record, "GET", "/api/files/list?token=secret&password=hunter2", 321);
        assertEquals("/api/files/list", record.path);
        assertEquals(321, record.bytesIn);
        assertFalse(record.path.contains("secret"));

        ConnectionMonitor.complete(record, 200, 654, false, "");
        assertEquals(0, ConnectionMonitor.getActiveCount());
        assertEquals(1, ConnectionMonitor.recent(10).size());
        ConnectionRecord completed = ConnectionMonitor.recent(10).get(0);
        assertEquals(ConnectionRecord.STATE_CLOSED, completed.state);
        assertEquals(200, completed.status);
        assertEquals(654, completed.bytesOut);
        assertTrue(completed.durationMillis() >= 0);
    }

    @Test
    public void recentHistoryIsBounded() {
        for (int i = 0; i < 205; i++) {
            ConnectionRecord record = ConnectionMonitor.begin("10.0.0." + (i % 250));
            ConnectionMonitor.complete(record, 200, 1, false, "");
        }
        assertEquals(0, ConnectionMonitor.getActiveCount());
        assertEquals(200, ConnectionMonitor.recent(1000).size());
        assertEquals(5, ConnectionMonitor.recent(5).size());
    }

    @Test
    public void safePathStripsQueryAndUnsafeCharacters() {
        assertEquals("/api/files/list", ConnectionRecord.safePath("/api/files/list?x=1"));
        assertEquals("/api/_files_/list", ConnectionRecord.safePath("/api/<files>/list"));
    }
}
