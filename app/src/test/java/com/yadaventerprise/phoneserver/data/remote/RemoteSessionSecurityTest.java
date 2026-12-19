package com.yadaventerprise.phoneserver.data.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class RemoteSessionSecurityTest {

    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        RemoteUserStore.reset();
        RemoteSessionStore.reset();
        RemoteDeviceStore.reset();
        RemoteSettingsStore.reset();
        RemoteUserStore.get(context).clear();
        RemoteSessionStore.get(context).clear();
        RemoteDeviceStore.get(context).clear();
        RemoteSettingsStore.get(context).clear();
    }

    @Test
    public void idleExpiryRejectsSessionWithoutExtendingIt() throws Exception {
        RemoteSessionStore store = RemoteSessionStore.get(context);
        RemoteSessionStore.Created created = store.create(
                RemoteSession.SUBJECT_USER, "user-1", 60 * 60_000L, "10.0.0.1", null, null);
        assertNotNull(created);

        RemoteSession stored = store.get(created.session.id);
        stored.lastSeenAt = System.currentTimeMillis() - 31 * 60_000L;
        // Persist mutated lastSeenAt through the JSON file (test-only).
        java.io.File file = new java.io.File(context.getFilesDir(), "remote/sessions.json");
        org.json.JSONObject root = com.yadaventerprise.phoneserver.data.database.JsonStorage.readJson(file);
        org.json.JSONArray arr = root.optJSONArray("sessions");
        for (int i = 0; i < arr.length(); i++) {
            org.json.JSONObject s = arr.getJSONObject(i);
            if (created.session.id.equals(s.optString("id"))) s.put("lastSeenAt", stored.lastSeenAt);
        }
        com.yadaventerprise.phoneserver.data.database.JsonStorage.writeJsonAtomic(file, root, true);
        RemoteSessionStore.reset();
        store = RemoteSessionStore.get(context);

        assertNull(store.verify(created.token, 30 * 60_000L));
        assertNull(store.verify(created.token, 30 * 60_000L)); // no resurrection
    }

    @Test
    public void revokedSessionCannotBeVerified() {
        RemoteSessionStore.Created created = RemoteSessionStore.get(context).create(
                RemoteSession.SUBJECT_USER, "user-1", 60_000L, "10.0.0.2", null, null);
        assertNotNull(RemoteSessionStore.get(context).verify(created.token, 30 * 60_000L));
        RemoteSessionStore.get(context).revoke(created.session.id);
        assertNull(RemoteSessionStore.get(context).verify(created.token, 30 * 60_000L));
    }

    @Test
    public void revokeSubjectRevokesAllSessionsForIdentity() {
        RemoteSessionStore store = RemoteSessionStore.get(context);
        RemoteSessionStore.Created a = store.create(RemoteSession.SUBJECT_USER, "user-1", 60_000L, "1.1.1.1", null, null);
        RemoteSessionStore.Created b = store.create(RemoteSession.SUBJECT_USER, "user-1", 60_000L, "1.1.1.2", null, null);
        RemoteSessionStore.Created other = store.create(RemoteSession.SUBJECT_USER, "user-2", 60_000L, "1.1.1.3", null, null);
        assertEquals(2, store.revokeSubjectCount(RemoteSession.SUBJECT_USER, "user-1"));
        assertNull(store.verify(a.token, 30 * 60_000L));
        assertNull(store.verify(b.token, 30 * 60_000L));
        assertNotNull(store.verify(other.token, 30 * 60_000L));
    }

    @Test
    public void rotationInvalidatesOldTokenButKeepsExpiry() {
        RemoteSessionStore store = RemoteSessionStore.get(context);
        RemoteSessionStore.Created created = store.create(RemoteSession.SUBJECT_USER, "user-1", 60_000L, "1.1.1.1", null, null);
        long expiresAt = created.session.expiresAt;
        RemoteSessionStore.Created rotated = store.rotate(created.token, 30 * 60_000L);
        assertNotNull(rotated);
        assertEquals(expiresAt, rotated.session.expiresAt);
        assertNull(store.verify(created.token, 30 * 60_000L));
        assertNotNull(store.verify(rotated.token, 30 * 60_000L));
    }

    @Test
    public void sessionGuardRejectsRevokedUserAndRevokesSessions() {
        RemoteUser user = new RemoteUser();
        user.username = "alice";
        user.displayName = "Alice";
        user.role = RemoteRole.VIEWER;
        user = RemoteUserStore.get(context).create(user, "password-12345");
        RemoteSessionStore.Created created = RemoteSessionStore.get(context).create(
                RemoteSession.SUBJECT_USER, user.id, 60_000L, "10.0.0.9", null, null);
        user.status = RemoteUser.STATUS_SUSPENDED;
        RemoteUserStore.get(context).save(user);

        assertNull(RemoteSessionGuard.verify(context, created.token, 30 * 60_000L));
        assertNull(RemoteSessionStore.get(context).verify(created.token, 30 * 60_000L));
    }

    @Test
    public void sessionGuardRejectsDisconnectedDevice() {
        RemoteDevice device = new RemoteDevice();
        device.id = "dev-1";
        device.name = "Tablet";
        device.disconnected = true;
        RemoteDeviceStore.get(context).register("dev-1", device);
        RemoteSessionStore.Created created = RemoteSessionStore.get(context).create(
                RemoteSession.SUBJECT_DEVICE, "dev-1", 60_000L, "10.0.0.9", null, null);

        assertNull(RemoteSessionGuard.verify(context, created.token, 30 * 60_000L));
        assertNull(RemoteSessionStore.get(context).verify(created.token, 30 * 60_000L));
    }
}
