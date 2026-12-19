package com.yadaventerprise.phoneserver.ui.security;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.security.MfaState;
import com.yadaventerprise.phoneserver.data.security.MfaStore;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecurityEventStore;

/** Local TOTP enrollment, verification, recovery and reset screen. */
public class TwoFactorAuthActivity extends AppCompatActivity {

    private MfaStore store;
    private MfaStore.Enrollment pending;
    private TextView status;
    private TextView details;
    private TextView message;
    private TextView recoveryCodes;
    private TextView manualSecret;
    private EditText codeInput;
    private EditText recoveryInput;
    private LinearLayout enrollmentCard;
    private ImageView qrImage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_two_factor_auth);
        store = MfaStore.get(getApplicationContext());

        status = findViewById(R.id.mfa_status);
        details = findViewById(R.id.mfa_details);
        message = findViewById(R.id.message);
        recoveryCodes = findViewById(R.id.recovery_codes);
        manualSecret = findViewById(R.id.manual_secret);
        codeInput = findViewById(R.id.code_input);
        recoveryInput = findViewById(R.id.recovery_input);
        enrollmentCard = findViewById(R.id.enrollment_card);
        qrImage = findViewById(R.id.qr_image);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.setup_button).setOnClickListener(v ->
                BiometricReauth.require(this, "Start TOTP setup", this::startEnrollment));
        findViewById(R.id.disable_button).setOnClickListener(v ->
                BiometricReauth.require(this, "Disable TOTP", this::disableMfa));
        findViewById(R.id.verify_button).setOnClickListener(v -> confirmEnrollment());
        findViewById(R.id.recovery_button).setOnClickListener(v -> useRecoveryCode());
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void startEnrollment() {
        pending = store.beginEnrollment("PhoneServer", "local-admin", System.currentTimeMillis());
        enrollmentCard.setVisibility(android.view.View.VISIBLE);
        qrImage.setImageBitmap(qrBitmap(pending.provisioningUri, 480));
        String secret = extractSecret(pending.provisioningUri);
        manualSecret.setText("Manual secret: " + secret);
        recoveryCodes.setText("Recovery codes (shown once):\n"
                + String.join("\n", pending.recoveryCodes));
        message.setText("Scan the QR code, then enter the current 6-digit code to enable TOTP.");
    }

    private void confirmEnrollment() {
        String code = codeInput.getText().toString().trim();
        boolean ok = pending != null && store.confirmEnrollment(code, System.currentTimeMillis());
        if (ok) {
            event(SecurityEvent.TYPE_MFA_ENABLED, SecurityEvent.SEVERITY_MEDIUM, "TOTP enrollment confirmed");
            message.setText("TOTP enabled. Store the recovery codes shown above offline.");
            pending = null;
            codeInput.setText("");
        } else {
            event(SecurityEvent.TYPE_MFA_FAILURE, SecurityEvent.SEVERITY_LOW,
                    "TOTP enrollment code rejected");
            message.setText("That code was invalid or expired. Try the current code from the app.");
        }
        render();
    }

    private void disableMfa() {
        store.disable();
        pending = null;
        enrollmentCard.setVisibility(android.view.View.GONE);
        event(SecurityEvent.TYPE_MFA_DISABLED, SecurityEvent.SEVERITY_HIGH, "TOTP disabled locally");
        message.setText("TOTP disabled. All recovery codes were invalidated.");
        render();
    }

    private void useRecoveryCode() {
        MfaStore.RecoveryResult result = store.useRecoveryCode(
                recoveryInput.getText().toString(), System.currentTimeMillis());
        if (result.ok) {
            event(SecurityEvent.TYPE_RECOVERY_USED, SecurityEvent.SEVERITY_HIGH,
                    "Recovery code consumed; " + result.remaining + " remaining");
            message.setText("Recovery code accepted. " + result.remaining + " codes remain.");
            recoveryInput.setText("");
        } else {
            event(SecurityEvent.TYPE_MFA_FAILURE, SecurityEvent.SEVERITY_MEDIUM,
                    "Recovery code rejected");
            message.setText("Recovery code invalid, already used, or MFA is locked.");
        }
        render();
    }

    private void render() {
        MfaState state = store.state();
        status.setText(state.enabled ? "TOTP: on" : "TOTP: off");
        details.setText(state.enabled
                ? "Enrolled " + time(state.enrolledAt)
                + (state.lastUsedAt > 0 ? " · last verified " + time(state.lastUsedAt) : "")
                + " · " + state.recoveryRemaining() + " recovery codes remain"
                : "Set up an authenticator app to add a second factor.");
    }

    private static String time(long millis) {
        return millis > 0 ? new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                .format(new java.util.Date(millis)) : "never";
    }

    private static String extractSecret(String uri) {
        int start = uri.indexOf("secret=");
        if (start < 0) return "";
        String rest = uri.substring(start + 7);
        int end = rest.indexOf('&');
        return end < 0 ? rest : rest.substring(0, end);
    }

    private void event(String type, String severity, String detail) {
        SecurityEvent event = new SecurityEvent();
        event.time = System.currentTimeMillis();
        event.type = type;
        event.severity = severity;
        event.ip = "local";
        event.method = "UI";
        event.path = "/security/mfa";
        event.detail = detail;
        SecurityEventStore.get(getApplicationContext()).append(event);
    }

    private static Bitmap qrBitmap(String content, int size) {
        try {
            BitMatrix matrix = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size);
            Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565);
            for (int x = 0; x < size; x++) {
                for (int y = 0; y < size; y++) {
                    bitmap.setPixel(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
                }
            }
            return bitmap;
        } catch (Exception e) {
            return null;
        }
    }
}
