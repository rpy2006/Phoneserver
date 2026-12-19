package com.yadaventerprise.phoneserver.data.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import com.yadaventerprise.phoneserver.data.security.InMemorySecretBox;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** Access password must never be persisted in plaintext. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ContentStorePasswordTest {

    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        ContentStore.reset();
        ContentStore.setSecretBox(new InMemorySecretBox());
        context = RuntimeEnvironment.getApplication();
        prefs = context.getSharedPreferences("server_config", Context.MODE_PRIVATE);
        prefs.edit().clear().commit();
    }

    @After
    public void tearDown() {
        ContentStore.reset();
    }

    @Test
    public void passwordIsStoredAsCiphertextOnly() {
        ContentStore.setPassword(context, "hunter2-secret");
        String stored = ContentStore.getStoredPasswordValue(context);
        assertFalse("plaintext password persisted", stored.contains("hunter2-secret"));
        assertTrue("missing encryption prefix", stored.startsWith("ks2:"));
        assertEquals("hunter2-secret", ContentStore.getPassword(context));
    }

    @Test
    public void legacyPlaintextIsMigratedOnFirstRead() {
        prefs.edit().putString("access_password", "legacy-pass").commit();
        assertEquals("legacy-pass", ContentStore.getPassword(context));
        assertFalse("legacy plaintext still present",
                prefs.getString("access_password", "").contains("legacy-pass"));
        assertTrue("migration did not encrypt",
                prefs.getString("access_password_encrypted", "").startsWith("ks2:"));
        assertEquals("legacy-pass", ContentStore.getPassword(context));
    }

    @Test
    public void unreadableCiphertextFailsClosed() {
        prefs.edit().putString("access_password_encrypted", "ks2:not-valid-ciphertext").commit();
        String resolved = ContentStore.getPassword(context);
        assertFalse("broken keystore opened the server", resolved.isEmpty());
        assertFalse("resolved value is the real password", "secret".equals(resolved));
    }

    @Test
    public void clearingPasswordRemovesBothStorageKeys() {
        ContentStore.setPassword(context, "temp");
        ContentStore.setPassword(context, "");
        assertEquals("", prefs.getString("access_password", ""));
        assertEquals("", prefs.getString("access_password_encrypted", ""));
        assertEquals("", ContentStore.getPassword(context));
    }
}
