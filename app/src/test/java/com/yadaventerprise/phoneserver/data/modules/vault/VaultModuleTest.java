package com.yadaventerprise.phoneserver.data.modules.vault;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.yadaventerprise.phoneserver.data.modules.ModuleSecretBox;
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
public class VaultModuleTest {

    @Before
    public void setUp() throws Exception {
        ModuleSecretBox.reset();
        VaultStore.reset();
        VaultStore store = VaultStore.get(RuntimeEnvironment.getApplication());
        store.saveConfig(new VaultConfig());
        store.clearAudit();
    }

    @Test
    public void initializeUnlockCreateRevealAndNeverExposeSecrets() throws Exception {
        assertTrue(VaultService.initialize(RuntimeEnvironment.getApplication(), "correct horse battery staple"));
        VaultStore store = VaultStore.get(RuntimeEnvironment.getApplication());
        VaultConfig config = store.getConfig();
        assertTrue(config.initialized);
        assertFalse(config.publicJson().has("wrappedDek"));
        assertFalse(config.publicJson().has("passphraseHash"));

        VaultEntry entry = VaultService.createEntry(RuntimeEnvironment.getApplication(),
                "correct horse battery staple", "", "GitHub", "me", "https://github.com",
                "s3cret!", "personal", "dev", false);
        VaultEntry loaded = store.find(entry.id);
        assertNotNull(loaded);
        assertTrue(VaultCrypto.isEncrypted(loaded.encryptedSecret));
        assertFalse(loaded.toStoredJson().toString().contains("s3cret!"));
        assertFalse(loaded.toPublicJson().has("secret"));
        assertTrue(loaded.toPublicJson().optBoolean("hasSecret"));

        VaultService.Reveal reveal = VaultService.reveal(RuntimeEnvironment.getApplication(),
                "correct horse battery staple", loaded);
        assertEquals("s3cret!", reveal.secret);
        assertEquals("personal", reveal.notes);
    }

    @Test
    public void wrongPassphraseFailsAndIsAudited() throws Exception {
        VaultService.initialize(RuntimeEnvironment.getApplication(), "correct horse battery staple");
        try {
            VaultService.unlock(RuntimeEnvironment.getApplication(), "wrong-passphrase");
            org.junit.Assert.fail("expected failure");
        } catch (IllegalArgumentException expected) {
        }
        VaultStore store = VaultStore.get(RuntimeEnvironment.getApplication());
        assertFalse(store.audit().isEmpty());
        assertEquals("unlock_failed", store.audit().get(0).action);
        assertFalse(store.audit().get(0).success);
    }

    @Test
    public void generatorProducesStrongPasswordsAndUrlPolicyBlocksBadSchemes() {
        String a = VaultPasswordGenerator.generate(20, true);
        String b = VaultPasswordGenerator.generate(20, true);
        assertEquals(20, a.length());
        assertNotEquals(a, b);
        assertEquals("https://example.com", VaultPolicy.normalizeUrl("https://example.com"));
        assertEquals("", VaultPolicy.normalizeUrl("javascript:alert(1)"));
        assertEquals("", VaultPolicy.normalizeUrl("file:///etc/passwd"));
    }
}
