package com.yadaventerprise.phoneserver.service;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.system.ControlSurfaceState;
import com.yadaventerprise.phoneserver.data.system.ControlSurfaceStateStore;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;
import com.yadaventerprise.phoneserver.ui.main.MainActivity;

/** Home-screen widget with real server status and Start/Stop/Open actions. */
public class ServerStatusWidgetProvider extends AppWidgetProvider {

    public static final String ACTION_WIDGET_START =
            "com.yadaventerprise.phoneserver.action.WIDGET_START";
    public static final String ACTION_WIDGET_STOP =
            "com.yadaventerprise.phoneserver.action.WIDGET_STOP";
    public static final String ACTION_WIDGET_REFRESH =
            "com.yadaventerprise.phoneserver.action.WIDGET_REFRESH";

    private static final int REQUEST_START = 9401;
    private static final int REQUEST_STOP = 9402;
    private static final int REQUEST_OPEN = 9403;
    private static final int REQUEST_REFRESH = 9404;

    /** Updates every installed widget instance; a no-op when none are placed. */
    public static void updateAll(Context context) {
        if (context == null) return;
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            if (manager == null) return;
            int[] ids = manager.getAppWidgetIds(
                    new ComponentName(context.getApplicationContext(), ServerStatusWidgetProvider.class));
            if (ids == null || ids.length == 0) return;
            for (int id : ids) {
                updateOne(context, manager, id);
            }
            ControlSurfaceStateStore store = ControlSurfaceStateStore.get(context);
            ControlSurfaceState state = store.get();
            state.widgetUpdateCount++;
            state.lastWidgetUpdateMillis = System.currentTimeMillis();
            store.save(state);
        } catch (RuntimeException ignored) {
            // Widget updates are best-effort; never crash the caller (service/foreground).
        }
    }

    public static RemoteViews buildViews(Context context, AppWidgetManager manager, int appWidgetId) {
        ServerStatusProvider.Snapshot snapshot = ServerStatusProvider.snapshot(context);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_server_status);
        views.setImageViewResource(R.id.widget_status_icon, snapshot.iconRes);
        views.setTextViewText(R.id.widget_title, snapshot.title);
        views.setTextViewText(R.id.widget_detail, snapshot.detail);

        views.setOnClickPendingIntent(R.id.widget_start_button,
                actionPendingIntent(context, appWidgetId, REQUEST_START, ACTION_WIDGET_START));
        views.setOnClickPendingIntent(R.id.widget_stop_button,
                actionPendingIntent(context, appWidgetId, REQUEST_STOP, ACTION_WIDGET_STOP));
        views.setOnClickPendingIntent(R.id.widget_open_button, openPendingIntent(context));
        views.setOnClickPendingIntent(R.id.widget_root,
                actionPendingIntent(context, appWidgetId, REQUEST_REFRESH, ACTION_WIDGET_REFRESH));
        return views;
    }

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        updateAll(context);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();
        if (ACTION_WIDGET_START.equals(action)
                || ACTION_WIDGET_STOP.equals(action)
                || ACTION_WIDGET_REFRESH.equals(action)) {
            ControlSurfaceStateStore store = ControlSurfaceStateStore.get(context);
            ControlSurfaceState state = store.get();
            if (!ACTION_WIDGET_REFRESH.equals(action)) {
                state.widgetClickCount++;
                state.lastWidgetClickMillis = System.currentTimeMillis();
                state.lastWidgetAction = ACTION_WIDGET_START.equals(action) ? "start" : "stop";
                ForegroundStartHelper.StartResult result = ACTION_WIDGET_START.equals(action)
                        ? ForegroundStartHelper.startServer(context, true)
                        : ForegroundStartHelper.stopServer(context);
                state.lastBlockedReason = result.accepted
                        ? "" : SystemLogSanitizer.sanitize(result.error);
            }
            store.save(state);
            updateAll(context);
            ServerTileService.requestRefresh(context);
            return;
        }
        super.onReceive(context, intent);
    }

    private static void updateOne(Context context, AppWidgetManager manager, int appWidgetId) {
        manager.updateAppWidget(appWidgetId, buildViews(context, manager, appWidgetId));
    }

    private static PendingIntent actionPendingIntent(Context context, int appWidgetId,
                                                     int requestCode, String action) {
        Intent intent = new Intent(context, ServerStatusWidgetProvider.class);
        intent.setAction(action);
        intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(context.getApplicationContext(),
                requestCode + appWidgetId, intent, flags);
    }

    private static PendingIntent openPendingIntent(Context context) {
        Intent intent = new Intent(context.getApplicationContext(), MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(context.getApplicationContext(), REQUEST_OPEN, intent, flags);
    }
}
