package com.yadaventerprise.phoneserver.data.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecurityEventStore;
import java.util.List;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Local UI and remote API must share one device-trust transition path. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class TrustedDeviceServiceTest {

    private Context context;
    private RemotePairingStore pairings;
    private RemoteDeviceStore devices;
    private RemoteSessionStore sessions;
    private SecurityEventStore events;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        RemotePairingStore.reset();
        RemoteDeviceStore.reset();
        RemoteSessionStore.reset();
        SecurityEventStore.reset();
        pairings = RemotePairingStore.get(context);
        devices = RemoteDeviceStore.get(context);
        sessions = RemoteSessionStore.get(context);
        events = SecurityEventStore.get(context);
        pairings.clear();
        devices.clear();
        sessions.clear();
        events.clear();
    }

    @Test
    public void approvalRegistersTrustedDeviceAndRecordsRealEvent() {
        RemotePairingStore.Created request = pairings.create("Kitchen tablet", 60_000L);
        RemotePairingRequest approved = TrustedDeviceService.approvePairing(
                context, request.request.id, "local-admin");
        assertNotNull(approved);
        assertFalse(approved.deviceId.isEmpty());
        RemoteDevice device = devices.get(approved.deviceId);
        assertNotNull(device);
        assertEquals("Kitchen tablet", device.name);
        assertTrue(device.disconnected);
        assertFalse(device.revoked);

        SecurityEventStore.Query query = new SecurityEventStore.Query();
        query.type = SecurityEvent.TYPE_DEVICE_APPROVED;
        List<SecurityEvent> recorded = events.read(query);
        assertEquals(1, recorded.size());
        assertTrue(recorded.get(0).detail.contains(approved.deviceId));
    }

    @Test
    public void approvalUsesReportedDeviceNameWhenAvailable() throws Exception {
        RemotePairingStore.Created request = pairings.create("Requested", 60_000L);
        JSONObject info = new JSONObject();
        info.put("model", "Pixel 8");
        info.put("manufacturer", "Google");
        pairings.submitDeviceInfo(request.request.id, "Living room tablet", info);
        RemotePairingRequest approved = TrustedDeviceService.approvePairing(
                context, request.request.id, "local-admin");
        assertNotNull(approved);
        RemoteDevice device = devices.get(approved.deviceId);
        assertNotNull(device);
        assertEquals("Living room tablet", device.name);
        assertEquals("Pixel 8", device.model);
    }

    @Test
    public void approvalOfConsumedRequestCreatesNoTrustedDevice() {
        RemotePairingStore.Created request = pairings.create("Old tablet", 60_000L);
        pairings.approve(request.request.id, "local-admin", "manual-id");
        int before = devices.all().size();
        assertNull(TrustedDeviceService.approvePairing(
                context, request.request.id, "local-admin"));
        assertEquals(before, devices.all().size());
    }

    @Test
    public void revocationEndsEverySessionAndRecordsCount() {
        RemotePairingStore.Created request = pairings.create("Tablet", 60_000L);
        RemotePairingRequest approved = TrustedDeviceService.approvePairing(
                context, request.request.id, "local-admin");
        String deviceId = approved.deviceId;
        RemoteSessionStore.Created a = sessions.create(RemoteSession.SUBJECT_DEVICE, deviceId,
                60_000L, "10.0.0.1", null, null);
        RemoteSessionStore.Created b = sessions.create(RemoteSession.SUBJECT_DEVICE, deviceId,
                60_000L, "10.0.0.2", null, null);
        RemoteSessionStore.Created other = sessions.create(RemoteSession.SUBJECT_DEVICE,
                "other-device", 60_000L, "10.0.0.3", null, null);

        RemoteDevice revoked = TrustedDeviceService.revokeDevice(context, deviceId, "theft");
        assertNotNull(revoked);
        assertTrue(revoked.revoked);
        assertTrue(revoked.sessionId.isEmpty());
        assertNull(sessions.verify(a.token, 30_000L));
        assertNull(sessions.verify(b.token, 30_000L));
        assertNotNull(sessions.verify(other.token, 30_000L));

        SecurityEventStore.Query query = new SecurityEventStore.Query();
        query.type = SecurityEvent.TYPE_DEVICE_REVOKED;
        List<SecurityEvent> recorded = events.read(query);
        assertEquals(1, recorded.size());
        assertTrue(recorded.get(0).detail.contains("2 session(s) ended"));
        assertTrue(recorded.get(0).detail.contains("theft"));
    }

    @Test
    public void revocationOfUnknownDeviceIsANoOp() {
        assertNull(TrustedDeviceService.revokeDevice(context, "missing", "test"));
        SecurityEventStore.Query query = new SecurityEventStore.Query();
        query.type = SecurityEvent.TYPE_DEVICE_REVOKED;
        assertTrue(events.read(query).isEmpty());
    }
}
