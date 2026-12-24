package com.yadaventerprise.phoneserver.ui.androidfeatures;

import android.os.Bundle;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.system.ControlSurfaceState;
import com.yadaventerprise.phoneserver.data.system.ControlSurfaceStateStore;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.service.ForegroundStartHelper;
import com.yadaventerprise.phoneserver.service.ServerStatusProvider;
import com.yadaventerprise.phoneserver.service.ServerStatusWidgetProvider;
import com.yadaventerprise.phoneserver.service.ServerTileService;
import java.text.DateFormat;
import java.util.Date;

/** Read-only diagnostics and manual controls for the Quick Settings tile. */
public class QuickSettingsTileActivity extends AppCompatActivity {

    private TextView statusText;
    private TextView diagnosticsText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_quick_settings_tile);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        statusText = findViewById(R.id.tile_status_text);
        diagnosticsText = findViewById(R.id.tile_diagnostics_text);

        findViewById(R.id.button_tile_start).setOnClickListener(v ->
                dispatch(ForegroundStartHelper.startServer(this, true), "start"));
        findViewById(R.id.button_tile_stop).setOnClickListener(v ->
                dispatch(ForegroundStartHelper.stopServer(this), "stop"));
        findViewById(R.id.button_tile_refresh).setOnClickListener(v -> {
            ServerTileService.requestRefresh(this);
            ServerStatusWidgetProvider.updateAll(this);
            refresh();
            Toast.makeText(this, "Tile refresh requested", Toast.LENGTH_SHORT).show();
        });
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void dispatch(ForegroundStartHelper.StartResult result, String action) {
        ControlSurfaceStateStore store = ControlSurfaceStateStore.get(this);
        ControlSurfaceState state = store.get();
        state.tileClickCount++;
        state.lastTileClickMillis = System.currentTimeMillis();
        state.lastTileAction = action;
        state.lastBlockedReason = result.accepted ? "" : SystemLogSanitizer.sanitize(result.error);
        store.save(state);
        ServerTileService.requestRefresh(this);
        ServerStatusWidgetProvider.updateAll(this);
        refresh();
        if (!result.accepted) {
            Toast.makeText(this, state.lastBlockedReason, Toast.LENGTH_LONG).show();
        }
    }

    private void refresh() {
        ServerStatusProvider.Snapshot snapshot = ServerStatusProvider.snapshot(this);
        statusText.setText(snapshot.title + " — " + snapshot.detail);
        ControlSurfaceState state = ControlSurfaceStateStore.get(this).get();
        DateFormat format = DateFormat.getDateTimeInstance();
        StringBuilder sb = new StringBuilder();
        sb.append("Tile taps: ").append(state.tileClickCount).append('\n');
        sb.append("Last tile action: ").append(state.lastTileAction.isEmpty()
                ? "none" : state.lastTileAction).append('\n');
        sb.append("Last tile tap: ").append(state.lastTileClickMillis > 0
                ? format.format(new Date(state.lastTileClickMillis)) : "none").append('\n');
        sb.append("Last blocked start: ").append(state.lastBlockedReason.isEmpty()
                ? "none" : state.lastBlockedReason).append('\n');
        sb.append("Tile service: ").append(
                android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N
                        ? "available on Android 7.0+" : "requires Android 7.0+");
        diagnosticsText.setText(sb.toString());
    }
}
