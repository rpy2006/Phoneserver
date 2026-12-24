package com.yadaventerprise.phoneserver.service;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import com.yadaventerprise.phoneserver.data.system.ControlSurfaceState;
import com.yadaventerprise.phoneserver.data.system.ControlSurfaceStateStore;
import com.yadaventerprise.phoneserver.data.system.ForegroundServiceState;
import com.yadaventerprise.phoneserver.data.system.SystemLogSanitizer;

/** Quick Settings tile showing real server status with Start/Stop routed through ForegroundStartHelper. */
public class ServerTileService extends TileService {

    /** Asks Android to re-bind the tile so its label/state reflect the latest status. */
    public static void requestRefresh(Context context) {
        if (context == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            TileService.requestListeningState(context,
                    new ComponentName(context.getApplicationContext(), ServerTileService.class));
        } catch (RuntimeException ignored) {
            // Tile refresh is best-effort; the next bind or tap reads live status.
        }
    }

    @Override
    public void onTileAdded() {
        super.onTileAdded();
        refreshTile();
    }

    @Override
    public void onStartListening() {
        super.onStartListening();
        refreshTile();
    }

    @Override
    public void onClick() {
        ServerStatusProvider.Snapshot snapshot = ServerStatusProvider.snapshot(this);
        ControlSurfaceStateStore store = ControlSurfaceStateStore.get(this);
        ControlSurfaceState state = store.get();
        state.tileClickCount++;
        state.lastTileClickMillis = System.currentTimeMillis();

        ForegroundStartHelper.StartResult result;
        if (snapshot.stopAction) {
            state.lastTileAction = "stop";
            result = ForegroundStartHelper.stopServer(this);
        } else {
            state.lastTileAction = "start";
            result = ForegroundStartHelper.startServer(this, true);
        }
        state.lastBlockedReason = result.accepted ? "" : SystemLogSanitizer.sanitize(result.error);
        store.save(state);
        refreshTile();
        ServerStatusWidgetProvider.updateAll(this);
    }

    private void refreshTile() {
        Tile tile = getQsTile();
        if (tile == null) return;
        try {
            ServerStatusProvider.Snapshot snapshot = ServerStatusProvider.snapshot(this);
            tile.setState(snapshot.active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            tile.setIcon(Icon.createWithResource(this, snapshot.iconRes));
            tile.setLabel(snapshot.title);
            tile.setContentDescription(snapshot.title + ": " + snapshot.detail);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.setSubtitle(snapshot.detail);
            }
            if (ForegroundServiceState.STATUS_FAILED.equals(snapshot.status)) {
                ControlSurfaceState state = ControlSurfaceStateStore.get(this).get();
                if (!state.lastBlockedReason.isEmpty()) {
                    tile.setContentDescription(snapshot.title + ": " + state.lastBlockedReason);
                }
            }
        } catch (RuntimeException ignored) {
            // Never crash the system UI when refreshing a tile.
        }
    }
}
