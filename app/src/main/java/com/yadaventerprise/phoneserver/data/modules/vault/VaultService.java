package com.yadaventerprise.phoneserver.data.modules.vault;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.storage.StorageLayout;
import org.json.JSONObject;

/** Password Vault operations; every secret access requires passphrase verification. */
public final class VaultService {

    private VaultService() {
    }

    public static final class Reveal {
        public final String secret;
        public final String notes;

        private Reveal(String secret, String notes) {
            this.secret = secret;
            this.notes = notes;
        }

        public JSONObject toJson() throws org.json.JSONException {
            return new JSONObject().put("secret", secret).put("notes", notes);
        }
    }

    /** Initializes the vault once with a strong passphrase and a fresh random DEK. */
    public static boolean initialize(Context context, String passphrase) throws Exception {
        Context app = context.getApplicationContext();
        VaultStore store = VaultStore.get(app);
        VaultConfig config = store.getConfig();
        String clean = VaultPolicy.normalizePassphrase(passphrase);
        if (clean.isEmpty()) throw new IllegalArgumentException("vault passphrase must be 12-256 characters");
        if (config.initialized) return false;
        byte[] dek = VaultCrypto.generateDek();
        config.passphraseHash = VaultCrypto.hashPassphrase(clean);
        config.wrappedDek = VaultCrypto.wrapDek(dek);
        config.initialized = true;
        store.saveConfig(config);
        audit(app, "vault_initialized", "", true);
        return true;
    }

    /** Verifies the passphrase and returns the unwrapped DEK, or throws. */
    public static byte[] unlock(Context context, String passphrase) throws Exception {
        Context app = context.getApplicationContext();
        VaultStore store = VaultStore.get(app);
        VaultConfig config = store.getConfig();
        if (!config.enabled || !config.initialized) {
            throw new IllegalStateException("vault is not initialized");
        }
        if (!VaultCrypto.verifyPassphrase(passphrase, config.passphraseHash)) {
            audit(app, "unlock_failed", "", false);
            throw new IllegalArgumentException("invalid vault passphrase");
        }
        try {
            return VaultCrypto.unwrapDek(config.wrappedDek);
        } catch (RuntimeException e) {
            audit(app, "unlock_failed", "", false);
            throw e;
        }
    }

    public static VaultEntry createEntry(Context context, String passphrase, String projectId,
                                         String title, String username, String url, String secret,
                                         String notes, String tags, boolean favorite) throws Exception {
        Context app = context.getApplicationContext();
        VaultStore store = VaultStore.get(app);
        VaultConfig config = store.getConfig();
        byte[] dek = unlock(app, passphrase);
        long now = System.currentTimeMillis();
        VaultEntry entry = new VaultEntry();
        entry.id = StorageLayout.generateId();
        entry.projectId = projectId == null ? "" : projectId.trim();
        entry.title = VaultPolicy.normalizeTitle(title);
        entry.username = VaultPolicy.normalizeUsername(username);
        entry.url = VaultPolicy.normalizeUrl(url);
        entry.tags = VaultPolicy.normalizeTags(tags);
        entry.encryptedSecret = VaultCrypto.encrypt(dek,
                VaultPolicy.normalizeSecret(secret, config.maxSecretChars));
        entry.encryptedNotes = VaultCrypto.encrypt(dek,
                VaultPolicy.normalizeNotes(notes, config.maxSecretChars));
        entry.favorite = favorite;
        entry.revision = 1;
        entry.createdAt = now;
        entry.updatedAt = now;
        if (entry.title.isEmpty() && entry.username.isEmpty() && entry.encryptedSecret.isEmpty()) {
            throw new IllegalArgumentException("title, username or secret is required");
        }
        if (!store.save(entry, config.maxEntries)) throw new IllegalStateException("vault entry limit reached");
        audit(app, "entry_created", entry.id, true);
        return entry;
    }

    public static VaultEntry updateEntry(Context context, String passphrase, VaultEntry current,
                                         String title, String username, String url, String secret,
                                         String notes, String tags, Boolean favorite) throws Exception {
        Context app = context.getApplicationContext();
        VaultStore store = VaultStore.get(app);
        VaultConfig config = store.getConfig();
        byte[] dek = unlock(app, passphrase);
        VaultEntry updated = VaultEntry.copy(current);
        if (title != null) updated.title = VaultPolicy.normalizeTitle(title);
        if (username != null) updated.username = VaultPolicy.normalizeUsername(username);
        if (url != null) updated.url = VaultPolicy.normalizeUrl(url);
        if (tags != null) updated.tags = VaultPolicy.normalizeTags(tags);
        if (secret != null) {
            updated.encryptedSecret = VaultCrypto.encrypt(dek,
                    VaultPolicy.normalizeSecret(secret, config.maxSecretChars));
        }
        if (notes != null) {
            updated.encryptedNotes = VaultCrypto.encrypt(dek,
                    VaultPolicy.normalizeNotes(notes, config.maxSecretChars));
        }
        if (favorite != null) updated.favorite = favorite;
        updated.revision = current.revision + 1;
        updated.updatedAt = System.currentTimeMillis();
        if (!store.save(updated, config.maxEntries)) throw new IllegalStateException("vault entry limit reached");
        audit(app, "entry_updated", updated.id, true);
        return updated;
    }

    /** Decrypts one secret on demand; caller must return it with no-store headers. */
    public static Reveal reveal(Context context, String passphrase, VaultEntry entry) throws Exception {
        Context app = context.getApplicationContext();
        byte[] dek = unlock(app, passphrase);
        Reveal reveal = new Reveal(VaultCrypto.decrypt(dek, entry.encryptedSecret),
                VaultCrypto.decrypt(dek, entry.encryptedNotes));
        audit(app, "secret_revealed", entry.id, true);
        return reveal;
    }

    public static boolean deleteEntry(Context context, String passphrase, String id) throws Exception {
        Context app = context.getApplicationContext();
        unlock(app, passphrase);
        boolean removed = VaultStore.get(app).delete(id);
        audit(app, "entry_deleted", id, removed);
        return removed;
    }

    public static void rotatePassphrase(Context context, String currentPassphrase,
                                        String newPassphrase) throws Exception {
        Context app = context.getApplicationContext();
        VaultStore store = VaultStore.get(app);
        VaultConfig config = store.getConfig();
        unlock(app, currentPassphrase);
        String clean = VaultPolicy.normalizePassphrase(newPassphrase);
        if (clean.isEmpty()) throw new IllegalArgumentException("new vault passphrase must be 12-256 characters");
        config.passphraseHash = VaultCrypto.hashPassphrase(clean);
        store.saveConfig(config);
        audit(app, "passphrase_rotated", "", true);
    }

    public static void audit(Context context, String action, String entryId, boolean success) {
        try {
            Context app = context.getApplicationContext();
            VaultStore store = VaultStore.get(app);
            store.appendAudit(VaultAuditEntry.create(action, entryId, success, System.currentTimeMillis()),
                    store.getConfig().maxAudit);
        } catch (Exception ignored) {
        }
    }
}
