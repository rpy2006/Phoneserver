package com.yadaventerprise.phoneserver.ui.security;

import android.app.AlertDialog;
import android.widget.EditText;
import android.widget.Toast;
import androidx.biometric.BiometricManager;
import androidx.fragment.app.FragmentActivity;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.security.TokenUtil;

/**
 * Local reauthentication gate for sensitive Security Center actions.
 *
 * <p>Biometrics confirm the person holding the device; they never replace
 * server-side authentication or authorization. When no strong biometric is
 * enrolled, the existing admin password is required instead. No biometric
 * result is sent to the HTTP server.
 */
public final class BiometricReauth {

    public interface Callback {
        void onAuthenticated();
    }

    private BiometricReauth() {
    }

    public static void require(FragmentActivity activity, String title, Callback callback) {
        int available = BiometricManager.from(activity)
                .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG);
        if (available == BiometricManager.BIOMETRIC_SUCCESS) {
            BiometricPrompt prompt = new BiometricPrompt(activity,
                    ContextCompat.getMainExecutor(activity),
                    new BiometricPrompt.AuthenticationCallback() {
                        @Override
                        public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                            callback.onAuthenticated();
                        }

                        @Override
                        public void onAuthenticationError(int errorCode, CharSequence errString) {
                            Toast.makeText(activity, "Reauthentication failed: " + errString,
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
            BiometricPrompt.PromptInfo info = new BiometricPrompt.PromptInfo.Builder()
                    .setTitle(title)
                    .setSubtitle("Confirm this local security change")
                    .setNegativeButtonText("Cancel")
                    .build();
            prompt.authenticate(info);
            return;
        }
        requirePassword(activity, title, callback);
    }

    private static void requirePassword(FragmentActivity activity, String title, Callback callback) {
        String configured = ContentStore.getPassword(activity);
        if (configured == null || configured.isEmpty()) {
            Toast.makeText(activity, "Set an access password before changing MFA settings",
                    Toast.LENGTH_LONG).show();
            return;
        }
        EditText input = new EditText(activity);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint("Access password");
        new AlertDialog.Builder(activity)
                .setTitle(title)
                .setMessage("Biometrics are not available. Re-enter the access password.")
                .setView(input)
                .setPositiveButton("Confirm", (dialog, which) -> {
                    String submitted = input.getText().toString();
                    if (TokenUtil.constantTimeEquals(submitted, configured)) {
                        callback.onAuthenticated();
                    } else {
                        Toast.makeText(activity, "Incorrect password", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
