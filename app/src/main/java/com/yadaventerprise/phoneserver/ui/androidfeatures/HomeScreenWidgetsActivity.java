package com.yadaventerprise.phoneserver.ui.androidfeatures;

import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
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

/** Read-only diagnostics and manual controls for the home-screen widget. */
public class HomeScreenWidgetsActivity extends AppCompatActivity {

    private TextView statusText;
    private TextView diagnosticsText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_home_screen_widgets);
        findViewById(R.id.back_button).setOnClickListener(v -> finish());
        statusText = findViewById(R.id.widget_status_text);
        diagnosticsText = findViewById(R.id.widget_diagnostics_text);

        findViewById(R.id.button_widget_start).setOnClickListener(v ->
                dispatch(ForegroundStartHelper.startServer(this, true), "start"));
        findViewById(R.id.button_widget_stop).setOnClickListener(v ->
                dispatch(ForegroundStartHelper.stopServer(this), "stop"));
        findViewById(R.id.button_widget_refresh).setOnClickListener(v -> {
            ServerStatusWidgetProvider.updateAll(this);
            ServerTileService.requestRefresh(this);
            refresh();
            Toast.makeText(this, "Widget refresh requested", Toast.LENGTH_SHORT).show();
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
        state.widgetClickCount++;
        state.lastWidgetClickMillis = System.currentTimeMillis();
        state.lastWidgetAction = action;
        state.lastBlockedReason = result.accepted ? "" : SystemLogSanitizer.sanitize(result.error);
        store.save(state);
        ServerStatusWidgetProvider.updateAll(this);
        ServerTileService.requestRefresh(this);
        refresh();
        if (!result.accepted) {
            Toast.makeText(this, state.lastBlockedReason, Toast.LENGTH_LONG).show();
        }
    }

    private void refresh() {
        ServerStatusProvider.Snapshot snapshot = ServerStatusProvider.snapshot(this);
        statusText.setText(snapshot.title + " — " + snapshot.detail);
        int widgetCount = 0;
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(this);
            if (manager != null) {
                int[] ids = manager.getAppWidgetIds(
                        new ComponentName(this, ServerStatusWidgetProvider.class));
                widgetCount = ids == null ? 0 : ids.length;
            }
        } catch (RuntimeException ignored) {
        }
        ControlSurfaceState state = ControlSurfaceStateStore.get(this).get();
        DateFormat format = DateFormat.getDateTimeInstance();
        StringBuilder sb = new StringBuilder();
        sb.append("Widget instances installed: ").append(widgetCount).append('\n');
        sb.append("Widget refreshes: ").append(state.widgetUpdateCount).append('\n');
        sb.append("Last refresh: ").append(state.lastWidgetUpdateMillis > 0
                ? format.format(new Date(state.lastWidgetUpdateMillis)) : "none").append('\n');
        sb.append("Widget taps: ").append(state.widgetClickCount).append('\n');
        sb.append("Last widget action: ").append(state.lastWidgetAction.isEmpty()
                ? "none" : state.lastWidgetAction).append('\n');
        sb.append("Last blocked start: ").append(state.lastBlockedReason.isEmpty()
                ? "none" : state.lastBlockedReason).append('\n');
        sb.append("Automatic polling: off (updates on status changes and taps)");
        diagnosticsText.setText(sb.toString());
    }
}
