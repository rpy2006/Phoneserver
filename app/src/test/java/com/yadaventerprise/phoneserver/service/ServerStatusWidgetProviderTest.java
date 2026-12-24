package com.yadaventerprise.phoneserver.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.TextView;
import com.yadaventerprise.phoneserver.R;
import com.yadaventerprise.phoneserver.data.system.ControlSurfaceState;
import com.yadaventerprise.phoneserver.data.system.ControlSurfaceStateStore;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceState;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceStateStore;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.shadows.ShadowAppWidgetManager;

/** Phase 4: home-screen widget renders real status and routes actions safely. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class ServerStatusWidgetProviderTest {

    private Context context;
    private Application app;
    private AppWidgetManager manager;
    private ShadowAppWidgetManager shadowManager;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        app = (Application) context;
        Shadows.shadowOf(app).clearStartedServices();
        ForegroundServiceStateStore.reset();
        ControlSurfaceStateStore.reset();
        ShadowAppWidgetManager.reset();
        ForegroundServiceStateStore.get(context).save(new ForegroundServiceState());
        manager = AppWidgetManager.getInstance(context);
        shadowManager = Shadows.shadowOf(manager);
    }

    @Test
    public void updateAllRendersRealStatusIntoWidgetViews() {
        int id = shadowManager.createWidget(
                ServerStatusWidgetProvider.class, R.layout.widget_server_status);
        int updatesBefore = ControlSurfaceStateStore.get(context).get().widgetUpdateCount;
        ServerStatusWidgetProvider.updateAll(context);

        ControlSurfaceState state = ControlSurfaceStateStore.get(context).get();
        assertEquals(updatesBefore + 1, state.widgetUpdateCount);
        assertTrue(state.lastWidgetUpdateMillis > 0);

        View view = shadowManager.getViewFor(id);
        assertNotNull(view);
        TextView title = view.findViewById(R.id.widget_title);
        TextView detail = view.findViewById(R.id.widget_detail);
        assertNotNull(title);
        assertNotNull(detail);
        assertEquals("PhoneServer off", title.getText().toString());
        assertEquals("Tap to start", detail.getText().toString());
        assertNotNull(view.findViewById(R.id.widget_start_button));
        assertNotNull(view.findViewById(R.id.widget_stop_button));
        assertNotNull(view.findViewById(R.id.widget_open_button));
    }

    @Test
    public void startActionDispatchesForegroundStartAndRecordsDiagnostics() {
        int id = shadowManager.createWidget(
                ServerStatusWidgetProvider.class, R.layout.widget_server_status);
        Intent broadcast = new Intent(context, ServerStatusWidgetProvider.class);
        broadcast.setAction(ServerStatusWidgetProvider.ACTION_WIDGET_START);
        broadcast.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        new ServerStatusWidgetProvider().onReceive(context, broadcast);

        Intent started = Shadows.shadowOf(app).getNextStartedService();
        assertNotNull(started);
        assertEquals(ServerService.ACTION_START, started.getAction());
        assertTrue(started.getBooleanExtra(ForegroundStartHelper.EXTRA_USER_INITIATED, false));

        ControlSurfaceState state = ControlSurfaceStateStore.get(context).get();
        assertEquals(1, state.widgetClickCount);
        assertEquals("start", state.lastWidgetAction);
        assertTrue(state.widgetUpdateCount >= 1);
    }

    @Test
    public void stopActionAndRefreshActionAreHandled() {
        int id = shadowManager.createWidget(
                ServerStatusWidgetProvider.class, R.layout.widget_server_status);
        Intent stop = new Intent(context, ServerStatusWidgetProvider.class);
        stop.setAction(ServerStatusWidgetProvider.ACTION_WIDGET_STOP);
        stop.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        new ServerStatusWidgetProvider().onReceive(context, stop);

        Intent started = Shadows.shadowOf(app).getNextStartedService();
        assertNotNull(started);
        assertEquals(ServerService.ACTION_STOP, started.getAction());
        assertEquals("stop", ControlSurfaceStateStore.get(context).get().lastWidgetAction);

        int updatesBefore = ControlSurfaceStateStore.get(context).get().widgetUpdateCount;
        Intent refresh = new Intent(context, ServerStatusWidgetProvider.class);
        refresh.setAction(ServerStatusWidgetProvider.ACTION_WIDGET_REFRESH);
        refresh.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id);
        new ServerStatusWidgetProvider().onReceive(context, refresh);
        assertEquals(updatesBefore + 1, ControlSurfaceStateStore.get(context).get().widgetUpdateCount);
        assertEquals("stop", ControlSurfaceStateStore.get(context).get().lastWidgetAction);
    }

    @Test
    public void updateAllIsNoOpWithoutInstalledWidgets() {
        ServerStatusWidgetProvider.updateAll(context);
        assertEquals(0, ControlSurfaceStateStore.get(context).get().widgetUpdateCount);
    }
}
