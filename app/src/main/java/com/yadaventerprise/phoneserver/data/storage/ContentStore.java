package com.yadaventerprise.phoneserver.data.storage;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import com.yadaventerprise.phoneserver.data.security.SecretBox;
import com.yadaventerprise.phoneserver.data.security.SecuritySecretStore;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Single place that knows where all served content lives, and holds the
 * access password used to protect file operations (local server and remote
 * connections both use this same concept).
 */
public class ContentStore {

    /** Default per-file upload ceiling when a project does not set its own. */
    public static final long DEFAULT_MAX_UPLOAD_BYTES = 512L * 1024 * 1024;
    /** Default per-project API request rate. */
    public static final int DEFAULT_RATE_LIMIT_PER_MINUTE = 240;

    public static final String DEFAULT_HTML =
            "<!DOCTYPE html>\n<html>\n<head><meta charset='utf-8'><title>My Phone Server</title></head>\n" +
            "<body style='font-family:sans-serif;background:#0D0F14;color:#F2F4F8;padding:24px'>\n" +
            "<h1>Hello from my Android server</h1>\n" +
            "<p>Edit this page from the PhoneServer app.</p>\n" +
            "</body>\n</html>";

    private static final String API_PREFS_NAME = "api_endpoints";
    private static final String CONFIG_PREFS_NAME = "server_config";
    /** Legacy plaintext value, read only to migrate old installs. Never written again. */
    private static final String KEY_LEGACY_PASSWORD = "access_password";
    /** Current value: Keystore-backed ciphertext produced by {@link SecretBox}. */
    private static final String KEY_PASSWORD_ENCRYPTED = "access_password_encrypted";
    private static final String KEY_USERNAME = "auth_username";
    private static final String KEY_START_ON_BOOT = "start_on_boot";
    private static final String KEY_ALLOW_REMOTE_ACCESS = "allow_remote_access";
    /** Default off: query-string credentials leak into browser history and proxy logs. */
    private static final String KEY_ALLOW_QUERY_PASSWORD = "allow_query_password";
    private static final String KEY_SHOW_HIDDEN_FILES = "show_hidden_files";
    private static final String KEY_DATA_ROOT = "data_root";
    private static final String KEY_ALLOWED_ORIGINS = "allowed_origins";
    private static final String KEY_RATE_LIMIT = "api_rate_limit_per_minute";
    private static final String KEY_DESIRED_RUNNING = "desired_running";

    /**
     * Folder holding everything served at "/" - index.html plus any CSS, JS,
     * images, or other assets the user has uploaded alongside it.
     */
    public static File getWebsiteDir(Context context) {
        File dir = new File(context.getFilesDir(), "website");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /** The site's entry point: website/index.html. */
    public static File getWebsiteFile(Context context) {
        return new File(getWebsiteDir(context), "index.html");
    }

    /**
     * Root folder that /files, /api/browse, uploads, etc. all operate under.
     * When "all files access" has been granted, this is the phone's real shared
     * storage root (so DCIM, Pictures, Movies, Download folders and everything
     * else are all reachable) - the same as what Gallery, a music player, or a
     * file manager app would see. Without that permission, we fall back to
     * this app's own private sandbox folder so nothing crashes.
     */
    public static File getPublicFilesDir(Context context) {
        if (hasFullStorageAccess(context)) {
            return Environment.getExternalStorageDirectory();
        }
        File dir = context.getExternalFilesDir("public");
        if (dir == null) {
            dir = new File(context.getFilesDir(), "public");
        }
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /** Where files pulled down from a remote PhoneServer are saved. */
    public static File getDownloadsDir(Context context) {
        if (hasFullStorageAccess(context)) {
            File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "PhoneServer");
            if (!dir.exists()) dir.mkdirs();
            return dir;
        }
        File dir = context.getExternalFilesDir("downloads");
        if (dir == null) {
            dir = new File(context.getFilesDir(), "downloads");
        }
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /** Scratch space for files opened with "View" before handing off to another app. */
    public static File getViewCacheDir(Context context) {
        File dir = new File(context.getCacheDir(), "view_cache");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static SharedPreferences getApiPrefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(API_PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static SharedPreferences getConfigPrefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(CONFIG_PREFS_NAME, Context.MODE_PRIVATE);
    }

    /**
     * Encryption seam for the access password. Production uses Android
     * Keystore; tests inject an equivalent box so no hardware key is needed.
     */
    private static final SecretBox DEFAULT_BOX = SecuritySecretStore.BOX;
    private static volatile SecretBox secretBox = DEFAULT_BOX;

    /**
     * Robolectric has no Android Keystore provider. This process-only box keeps
     * host unit tests meaningful; real Android devices always use the Keystore
     * box above because {@link #isHostTest()} is false there.
     */
    private static final SecretBox HOST_BOX = new HostSecretBox();

    /**
     * Unguessable stand-in returned when stored ciphertext cannot be opened.
     * Authentication compares against this value and therefore fails closed:
     * a broken Keystore must never turn a protected server into an open one.
     */
    private static final String UNREADABLE_PASSWORD = "unreadable:" + UUID.randomUUID();

    public static void setSecretBox(SecretBox box) {
        secretBox = box == null ? DEFAULT_BOX : box;
    }

    public static synchronized void reset() {
        secretBox = DEFAULT_BOX;
    }

    private static SecretBox crypto() {
        SecretBox box = secretBox;
        if (box != DEFAULT_BOX || !isHostTest()) return box;
        return HOST_BOX;
    }

    private static boolean isHostTest() {
        try {
            return "robolectric".equalsIgnoreCase(android.os.Build.FINGERPRINT);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Empty string means "no password set" - this device's server is open on the local network. */
    public static String getPassword(Context context) {
        SharedPreferences prefs = getConfigPrefs(context);
        String encrypted = prefs.getString(KEY_PASSWORD_ENCRYPTED, "");
        if (encrypted != null && !encrypted.isEmpty()) {
            try {
                SecretBox box = crypto();
                if (box.isEncrypted(encrypted)) {
                    String plain = box.decrypt(encrypted);
                    return plain == null ? "" : plain;
                }
                // Older ciphertext version: open with the production box, then
                // immediately re-wrap under the current installed box/key.
                String plain = SecuritySecretStore.BOX.decrypt(encrypted);
                setPassword(context, plain);
                return plain == null ? "" : plain;
            } catch (RuntimeException e) {
                // Fail closed. See UNREADABLE_PASSWORD.
                return UNREADABLE_PASSWORD;
            }
        }
        String legacy = prefs.getString(KEY_LEGACY_PASSWORD, "");
        if (legacy == null || legacy.isEmpty()) return "";
        // One-time migration: move the plaintext value into encrypted storage.
        setPassword(context, legacy);
        return legacy;
    }

    public static void setPassword(Context context, String password) {
        SharedPreferences prefs = getConfigPrefs(context);
        SharedPreferences.Editor editor = prefs.edit();
        editor.remove(KEY_LEGACY_PASSWORD);
        if (password == null || password.isEmpty()) {
            editor.remove(KEY_PASSWORD_ENCRYPTED);
        } else {
            editor.putString(KEY_PASSWORD_ENCRYPTED, crypto().encrypt(password));
        }
        editor.apply();
    }

    /** Raw stored value, for diagnostics and redaction tests only. Never log this. */
    static String getStoredPasswordValue(Context context) {
        SharedPreferences prefs = getConfigPrefs(context);
        String encrypted = prefs.getString(KEY_PASSWORD_ENCRYPTED, "");
        return encrypted == null || encrypted.isEmpty()
                ? prefs.getString(KEY_LEGACY_PASSWORD, "") : encrypted;
    }

    /** Optional - paired with the password for Basic Auth. Empty means username isn't checked. */
    public static String getUsername(Context context) {
        return getConfigPrefs(context).getString(KEY_USERNAME, "");
    }

    public static void setUsername(Context context, String username) {
        getConfigPrefs(context).edit().putString(KEY_USERNAME, username).apply();
    }

    public static boolean getStartOnBoot(Context context) {
        return getConfigPrefs(context).getBoolean(KEY_START_ON_BOOT, false);
    }

    public static void setStartOnBoot(Context context, boolean enabled) {
        getConfigPrefs(context).edit().putBoolean(KEY_START_ON_BOOT, enabled).apply();
    }

    public static boolean getServerDesiredRunning(Context context) {
        return getConfigPrefs(context).getBoolean(KEY_DESIRED_RUNNING, false);
    }

    public static void setServerDesiredRunning(Context context, boolean running) {
        getConfigPrefs(context).edit().putBoolean(KEY_DESIRED_RUNNING, running).apply();
    }

    /** Master switch for the file-management API surface (/files, /api/browse, /api/upload, etc.)
     *  The website ("/") and custom /api/* endpoints keep working either way. */
    public static boolean getAllowRemoteAccess(Context context) {
        return getConfigPrefs(context).getBoolean(KEY_ALLOW_REMOTE_ACCESS, true);
    }

    public static void setAllowRemoteAccess(Context context, boolean enabled) {
        getConfigPrefs(context).edit().putBoolean(KEY_ALLOW_REMOTE_ACCESS, enabled).apply();
    }

    /** Legacy {@code ?pw=} transport. Off by default; header or Basic auth is preferred. */
    public static boolean getAllowQueryPassword(Context context) {
        return getConfigPrefs(context).getBoolean(KEY_ALLOW_QUERY_PASSWORD, false);
    }

    public static void setAllowQueryPassword(Context context, boolean enabled) {
        getConfigPrefs(context).edit().putBoolean(KEY_ALLOW_QUERY_PASSWORD, enabled).apply();
    }

    /** When false (the default), files/folders starting with "." are hidden from browsing. */
    public static boolean getShowHiddenFiles(Context context) {
        return getConfigPrefs(context).getBoolean(KEY_SHOW_HIDDEN_FILES, false);
    }

    public static void setShowHiddenFiles(Context context, boolean show) {
        getConfigPrefs(context).edit().putBoolean(KEY_SHOW_HIDDEN_FILES, show).apply();
    }

    // ---- Data platform configuration ----

    /**
     * Root directory for the SQL/file data platform. Defaults to an
     * app-private directory on external storage (falling back to internal
     * storage) so it survives app updates and is never world-readable.
     * Overridable from Advanced Settings for advanced deployments.
     */
    public static File getDataRoot(Context context) {
        String configured = getConfigPrefs(context).getString(KEY_DATA_ROOT, "");
        if (configured != null && !configured.trim().isEmpty()) {
            File custom = new File(configured.trim());
            try {
                if (!custom.exists()) custom.mkdirs();
                if (custom.isDirectory() && custom.canWrite()) return custom;
            } catch (Exception ignored) {
                // fall through to the default below
            }
        }
        File external = context.getExternalFilesDir("phoneserver-data");
        if (external != null) {
            if (!external.exists()) external.mkdirs();
            return external;
        }
        File internal = new File(context.getFilesDir(), "phoneserver-data");
        if (!internal.exists()) internal.mkdirs();
        return internal;
    }

    public static void setDataRoot(Context context, String path) {
        getConfigPrefs(context).edit().putString(KEY_DATA_ROOT, path == null ? "" : path.trim()).apply();
    }

    public static StorageLayout getStorageLayout(Context context) {
        return new StorageLayout(getDataRoot(context));
    }

    /**
     * Comma separated list of allowed browser origins for cross-origin API
     * requests. "*" keeps the historic permissive behaviour; an empty value
     * disables CORS headers entirely (same-origin only). Bearer/password
     * credentials are never combined with {@code Access-Control-Allow-Credentials}.
     */
    public static String getAllowedOrigins(Context context) {
        return getConfigPrefs(context).getString(KEY_ALLOWED_ORIGINS, "*");
    }

    public static void setAllowedOrigins(Context context, String origins) {
        getConfigPrefs(context).edit().putString(KEY_ALLOWED_ORIGINS, origins == null ? "" : origins.trim()).apply();
    }

    /** Per-IP API requests allowed per minute. */
    public static int getApiRateLimitPerMinute(Context context) {
        return getConfigPrefs(context).getInt(KEY_RATE_LIMIT, DEFAULT_RATE_LIMIT_PER_MINUTE);
    }

    public static void setApiRateLimitPerMinute(Context context, int perMinute) {
        getConfigPrefs(context).edit().putInt(KEY_RATE_LIMIT, Math.max(10, perMinute)).apply();
    }

    /**
     * Resolves a "/"-separated relative path (as sent by a client, e.g. "Pictures/trip")
     * to a File under the public files root, refusing any path that tries to escape
     * that root via "..". Returns null if the path is unsafe.
     */
    public static File resolveSafePath(Context context, String relativePath) {
        return resolveSafePathUnder(getPublicFilesDir(context), relativePath);
    }

    /** Same safety guarantee as resolveSafePath, but rooted at the website folder instead. */
    public static File resolveSafeWebsitePath(Context context, String relativePath) {
        return resolveSafePathUnder(getWebsiteDir(context), relativePath);
    }

    private static File resolveSafePathUnder(File root, String relativePath) {
        if (relativePath == null) relativePath = "";
        relativePath = relativePath.replaceAll("^/+", "");
        if (relativePath.isEmpty()) return root;

        File target = new File(root, relativePath);
        try {
            String rootCanonical = root.getCanonicalPath();
            String targetCanonical = target.getCanonicalPath();
            if (!targetCanonical.equals(rootCanonical)
                    && !targetCanonical.startsWith(rootCanonical + File.separator)) {
                return null;
            }
        } catch (Exception e) {
            return null;
        }
        return target;
    }

    /** True if a filename or folder name should be treated as hidden (starts with "."). */
    public static boolean isHiddenName(String name) {
        return name != null && name.startsWith(".");
    }

    // ---- storage permission handling ----

    /** True if this app can read/write anywhere on the device's shared storage. */
    public static boolean hasFullStorageAccess(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                return Environment.isExternalStorageManager();
            } catch (RuntimeException e) {
                // Some ROMs/framework states throw instead of returning false.
                return false;
            }
        }
        return ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Sends the user to the right place to grant full storage access. */
    public static void requestFullStorageAccess(Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
                intent.setData(Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(intent);
            } catch (Exception e) {
                activity.startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        } else {
            ActivityCompat.requestPermissions(activity,
                    new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
                            android.Manifest.permission.READ_EXTERNAL_STORAGE}, 200);
        }
    }

    /** Tells the system media scanner about a new/changed file so Gallery, Music, and Video
     *  apps pick it up immediately instead of waiting for the next full device scan. */
    public static void scanFile(Context context, File file) {
        try {
            MediaScannerConnection.scanFile(context.getApplicationContext(),
                    new String[]{file.getAbsolutePath()}, null, null);
        } catch (Exception ignored) {
        }
    }

    /** Process-local AES/GCM box used only by host unit tests. */
    private static final class HostSecretBox implements SecretBox {
        private static final String PREFIX = "ks2:";
        private final SecretKey key;

        HostSecretBox() {
            try {
                KeyGenerator generator = KeyGenerator.getInstance("AES");
                generator.init(256, new SecureRandom());
                key = generator.generateKey();
            } catch (Exception e) {
                throw new IllegalStateException("host test box unavailable", e);
            }
        }

        @Override
        public String encrypt(String plain) {
            if (plain == null || plain.isEmpty()) return "";
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, key);
                byte[] iv = cipher.getIV();
                byte[] enc = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
                byte[] combined = new byte[1 + iv.length + enc.length];
                combined[0] = (byte) iv.length;
                System.arraycopy(iv, 0, combined, 1, iv.length);
                System.arraycopy(enc, 0, combined, 1 + iv.length, enc.length);
                return PREFIX + Base64.getEncoder().encodeToString(combined);
            } catch (Exception e) {
                throw new IllegalStateException("host test encrypt failed", e);
            }
        }

        @Override
        public String decrypt(String value) {
            if (!isEncrypted(value)) throw new IllegalArgumentException("bad ciphertext");
            try {
                byte[] combined = Base64.getDecoder().decode(value.substring(PREFIX.length()));
                int ivLen = combined[0] & 0xff;
                byte[] iv = new byte[ivLen];
                byte[] enc = new byte[combined.length - 1 - ivLen];
                System.arraycopy(combined, 1, iv, 0, ivLen);
                System.arraycopy(combined, 1 + ivLen, enc, 0, enc.length);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
                return new String(cipher.doFinal(enc), StandardCharsets.UTF_8);
            } catch (Exception e) {
                throw new IllegalStateException("host test decrypt failed", e);
            }
        }

        @Override
        public boolean isEncrypted(String value) {
            return value != null && value.startsWith(PREFIX);
        }
    }
}
