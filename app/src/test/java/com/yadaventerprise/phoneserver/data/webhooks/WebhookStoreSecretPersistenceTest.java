package com.yadaventerprise.phoneserver.data.webhooks;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.InMemorySecretBox;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

/** HMAC secrets must survive restarts without ever appearing in JSON. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class WebhookStoreSecretPersistenceTest {

    private Context context;
    private File file;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        WebhookStore.reset();
        WebhookStore.setSecretBox(new InMemorySecretBox());
        file = new File(context.getFilesDir(), "webhooks/webhooks.json");
        for (WebhookConfig config : WebhookStore.get(context).all()) {
            WebhookStore.get(context).delete(config.id);
        }
    }

    @After
    public void tearDown() {
        WebhookStore.setSecretBox(null);
        WebhookStore.reset();
    }

    private String rawFile() throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private String storedJson() throws Exception {
        return JsonStorage.readJsonArray(file).toString();
    }

    @Test
    public void secretSurvivesSaveAndReloadAsCiphertext() throws Exception {
        WebhookConfig config = new WebhookConfig();
        config.id = "hook-1";
        config.name = "Alerts";
        config.url = "https://example.com/hook";
        config.secret = "hmac-secret-123";
        WebhookStore.get(context).save(config);

        String stored = storedJson();
        assertFalse("plaintext HMAC secret written to JSON", stored.contains("hmac-secret-123"));
        assertTrue(stored.contains("secretEncrypted"));
        assertTrue(stored.contains("ks2:"));
        assertFalse("plaintext secret never written to file", rawFile().contains("hmac-secret-123"));

        WebhookStore.reset();
        List<WebhookConfig> loaded = WebhookStore.get(context).all();
        assertEquals(1, loaded.size());
        assertEquals("hmac-secret-123", loaded.get(0).secret);
        assertTrue(loaded.get(0).hasSecret());
    }

    @Test
    public void deliveryStatusUpdateDoesNotLoseSecret() throws Exception {
        WebhookConfig config = new WebhookConfig();
        config.id = "hook-2";
        config.url = "https://example.com/hook";
        config.secret = "signing-key";
        WebhookStore.get(context).save(config);
        WebhookStore.get(context).recordDelivery("hook-2", false, 500, "HTTP 500");

        WebhookStore.reset();
        WebhookConfig loaded = WebhookStore.get(context).get("hook-2");
        assertNotNull(loaded);
        assertEquals("signing-key", loaded.secret);
        assertEquals("failed", loaded.lastStatus);
        assertFalse(storedJson().contains("signing-key"));
    }

    @Test
    public void legacyPlaintextIsMigratedOnSave() throws Exception {
        JSONArray array = new JSONArray();
        JSONObject legacy = new JSONObject();
        legacy.put("id", "legacy");
        legacy.put("url", "https://example.com/hook");
        legacy.put("secret", "legacy-hmac");
        array.put(legacy);
        JsonStorage.writeJsonArrayAtomic(file, array, true);

        WebhookStore.reset();
        WebhookConfig loaded = WebhookStore.get(context).get("legacy");
        assertNotNull(loaded);
        assertEquals("legacy-hmac", loaded.secret);

        WebhookStore.get(context).save(loaded);
        assertFalse(storedJson().contains("legacy-hmac"));
        WebhookStore.reset();
        assertEquals("legacy-hmac", WebhookStore.get(context).get("legacy").secret);
    }

    @Test
    public void unreadableCiphertextFailsClosed() throws Exception {
        WebhookConfig config = new WebhookConfig();
        config.id = "broken";
        config.url = "https://example.com/hook";
        config.secret = "original";
        WebhookStore.get(context).save(config);

        // A different process key cannot open the stored ciphertext.
        WebhookStore.setSecretBox(new InMemorySecretBox());
        WebhookStore.reset();
        WebhookConfig loaded = WebhookStore.get(context).get("broken");
        assertNotNull(loaded);
        assertEquals("", loaded.secret);
        assertFalse(loaded.hasSecret());
    }
}
