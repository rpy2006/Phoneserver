package com.yadaventerprise.phoneserver.ui.security;

import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.remote.RemoteSession;
import com.yadaventerprise.phoneserver.data.remote.RemoteSessionStore;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettings;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettingsStore;
import com.yadaventerprise.phoneserver.data.security.SecurityEvent;
import com.yadaventerprise.phoneserver.data.security.SecurityEventStore;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Lists real remote sessions and allows local revocation of any of them. */
public class ActiveSessionsActivity extends AppCompatActivity {

    private TextView summary;
    private TextView policy;
    private LinearLayout container;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_active_sessions);
        summary = findViewById(R.id.session_summary);
        policy = findViewById(R.id.session_policy);
        container = findViewById(R.id.sessions_container);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        findViewById(R.id.logout_all_button).setOnClickListener(v ->
                BiometricReauth.require(this, "Log out all sessions", () -> {
                    int revoked = RemoteSessionStore.get(getApplicationContext()).revokeAll();
                    recordEvent("all remote sessions revoked locally",
                            SecurityEvent.SEVERITY_MEDIUM);
                    Toast.makeText(this, "Revoked " + revoked + " session(s)", Toast.LENGTH_SHORT).show();
                    load();
                }));
    }

    @Override
    protected void onResume() {
        super.onResume();
        load();
    }

    private void load() {
        new Thread(() -> {
            RemoteSettings settings = RemoteSettingsStore.get(getApplicationContext()).get();
            List<RemoteSession> sessions = RemoteSessionStore.get(getApplicationContext()).all();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                int active = 0;
                long now = System.currentTimeMillis();
                long idle = settings.sessionIdleMinutes * 60_000L;
                for (RemoteSession session : sessions) {
                    if (session.isActive(now, idle)) active++;
                }
                summary.setText("Active sessions: " + active + " of " + sessions.size() + " stored");
                policy.setText("Absolute limit: " + settings.sessionTtlMinutes + " min · idle limit: "
                        + settings.sessionIdleMinutes + " min");
                container.removeAllViews();
                for (RemoteSession session : sessions) container.addView(card(session, now, idle));
            });
        }).start();
    }

    private LinearLayout card(RemoteSession session, long now, long idle) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_home_card);
        int p = dp(16);
        card.setPadding(p, p, p, p);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(10);
        card.setLayoutParams(params);

        TextView title = new TextView(this);
        title.setText(session.subjectType + ":" + session.subjectId);
        title.setTextColor(getResources().getColor(R.color.home_text_primary));
        title.setTextSize(14);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(title);

        TextView detail = new TextView(this);
        boolean active = session.isActive(now, idle);
        detail.setText("IP " + safe(session.ip)
                + " · started " + time(session.createdAt)
                + " · last seen " + time(session.lastSeenAt)
                + " · expires " + time(session.expiresAt)
                + " · " + (active ? "active" : "inactive/revoked"));
        detail.setTextColor(getResources().getColor(R.color.home_text_secondary));
        detail.setTextSize(11);
        card.addView(detail);

        if (!session.revoked) {
            Button revoke = new Button(this);
            revoke.setText("Revoke session");
            revoke.setAllCaps(false);
            revoke.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            revoke.setOnClickListener(v -> BiometricReauth.require(this,
                    "Revoke session", () -> {
                        RemoteSessionStore.get(getApplicationContext()).revoke(session.id);
                        recordEvent("remote session revoked locally", SecurityEvent.SEVERITY_LOW);
                        Toast.makeText(this, "Session revoked", Toast.LENGTH_SHORT).show();
                        load();
                    }));
            card.addView(revoke);
        }
        return card;
    }

    private void recordEvent(String detail, String severity) {
        new Thread(() -> {
            try {
                SecurityEvent event = new SecurityEvent();
                event.time = System.currentTimeMillis();
                event.type = SecurityEvent.TYPE_SESSION_REVOKED;
                event.severity = severity;
                event.detail = detail;
                SecurityEventStore.get(getApplicationContext()).append(event);
            } catch (Exception ignored) {
            }
        }).start();
    }

    private static String safe(String value) {
        return value == null || value.trim().isEmpty() ? "unknown" : value;
    }

    private static String time(long millis) {
        if (millis <= 0) return "unknown";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date(millis));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
