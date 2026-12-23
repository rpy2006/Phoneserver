package com.yadaventerprise.phoneserver.ui.androidfeatures;

import android.os.Bundle;
import android.os.Handler;
import android.widget.Switch;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceState;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceStateStore;
import com.yadaventerprise.phoneserver.service.ServerService;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Phase 1 control and diagnostics screen for boot/reboot startup behaviour. */
public class StartupRebootActivity extends AppCompatActivity {

    private static final long REFRESH_INTERVAL_MS = 3_000L;

    private final Handler handler = new Handler();
    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, REFRESH_INTERVAL_MS);
        }
    };

    private Switch startOnBootSwitch;
    private TextView bootDiagnosticsText;
    private TextView desiredRunningText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_startup_reboot);

        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        startOnBootSwitch = findViewById(R.id.switch_start_on_boot);
        bootDiagnosticsText = findViewById(R.id.boot_diagnostics_text);
        desiredRunningText = findViewById(R.id.desired_running_text);

        startOnBootSwitch.setChecked(ContentStore.getStartOnBoot(this));
        startOnBootSwitch.setOnCheckedChangeListener((button, isChecked) -> {
            if (isChecked == ContentStore.getStartOnBoot(this)) return;
            ContentStore.setStartOnBoot(this, isChecked);
            refresh();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshRunnable.run();
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refreshRunnable);
        super.onPause();
    }

    private void refresh() {
        ForegroundServiceState state = ForegroundServiceStateStore.get(this).get();
        startOnBootSwitch.setChecked(ContentStore.getStartOnBoot(this));

        StringBuilder boot = new StringBuilder();
        boot.append("Last boot startup request: ").append(formatTime(state.lastBootAttemptMillis));
        boot.append('\n');
        boot.append("Blocked boot/background starts: ").append(state.bootBlockedCount);
        if (!state.lastStartError.isEmpty()) {
            boot.append('\n').append("Last start error: ").append(state.lastStartError);
        }
        bootDiagnosticsText.setText(boot.toString());

        boolean desired = ContentStore.getServerDesiredRunning(this);
        desiredRunningText.setText(desired
                ? "Desired running: ON — opening PhoneServer will request a foreground restart if the server is not running."
                : "Desired running: OFF — PhoneServer will not restart the server after process death.");
    }

    private static String formatTime(long millis) {
        if (millis <= 0) return "never";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(millis));
    }
}
