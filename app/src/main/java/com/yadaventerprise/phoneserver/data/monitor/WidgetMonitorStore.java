package com.yadaventerprise.phoneserver.data.monitor;

import android.content.Context;
import android.util.Log;
import com.yadaventerprise.phoneserver.data.database.JsonStorage;
import com.yadaventerprise.phoneserver.data.security.SecurityPaths;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Encrypted, app-private bounded sample history and traffic baselines for the widget. */
public final class WidgetMonitorStore {

    public static final int MAX_SAMPLES = 48;
    public static final long MIN_SAMPLE_INTERVAL_MS = 5_000L;
    public static final long MAX_RATE_WINDOW_MS = 10 * 60 * 1000L;

    public static final class State {
        /** Monotonic SystemClock.elapsedRealtime() of the last sample. */
        public long lastSampleElapsed;
        public long lastDeviceRxBytes = -1;
        public long lastDeviceTxBytes = -1;
        public long lastServerUpBytes = -1;
        public long lastServerDownBytes = -1;
        public final List<WidgetMetricSample> samples = new ArrayList<>();
    }

    private static volatile WidgetMonitorStore instance;
    private final File file;
    private final Object lock = new Object();

    private WidgetMonitorStore(File file) {
        this.file = file;
    }

    public static WidgetMonitorStore get(Context context) {
        if (instance == null) {
            synchronized (WidgetMonitorStore.class) {
                if (instance == null) {
                    File dir = new File(context.getApplicationContext().getFilesDir(), "system");
                    if (!dir.exists()) dir.mkdirs();
                    SecurityPaths.restrict(dir);
                    instance = new WidgetMonitorStore(new File(dir, "widget-monitor-state.json"));
                }
            }
        }
        return instance;
    }

    public static synchronized void reset() {
        instance = null;
    }

    public State load() {
        synchronized (lock) {
            State state = new State();
            try {
                JSONObject j = JsonStorage.readJson(file);
                state.lastSampleElapsed = Math.max(0, j.optLong("lastSampleElapsed"));
                state.lastDeviceRxBytes = j.optLong("lastDeviceRxBytes", -1);
                state.lastDeviceTxBytes = j.optLong("lastDeviceTxBytes", -1);
                state.lastServerUpBytes = j.optLong("lastServerUpBytes", -1);
                state.lastServerDownBytes = j.optLong("lastServerDownBytes", -1);
                JSONArray arr = j.optJSONArray("samples");
                if (arr != null) {
                    int start = Math.max(0, arr.length() - MAX_SAMPLES);
                    for (int i = start; i < arr.length(); i++) {
                        WidgetMetricSample sample = WidgetMetricSample.fromJson(arr.optJSONObject(i));
                        if (sample.time > 0) state.samples.add(sample);
                    }
                }
            } catch (Exception e) {
                Log.w("WidgetMonitorStore", "read failed", e);
            }
            return state;
        }
    }

    public void save(State state) {
        if (state == null) return;
        synchronized (lock) {
            try {
                JSONObject j = new JSONObject();
                j.put("lastSampleElapsed", Math.max(0, state.lastSampleElapsed));
                j.put("lastDeviceRxBytes", state.lastDeviceRxBytes);
                j.put("lastDeviceTxBytes", state.lastDeviceTxBytes);
                j.put("lastServerUpBytes", state.lastServerUpBytes);
                j.put("lastServerDownBytes", state.lastServerDownBytes);
                JSONArray arr = new JSONArray();
                int start = Math.max(0, state.samples.size() - MAX_SAMPLES);
                for (int i = start; i < state.samples.size(); i++) {
                    arr.put(state.samples.get(i).toJson());
                }
                j.put("samples", arr);
                JsonStorage.writeJsonAtomic(file, j, true);
                SecurityPaths.restrict(file);
            } catch (Exception e) {
                Log.e("WidgetMonitorStore", "save failed", e);
            }
        }
    }

    public void clear() {
        synchronized (lock) {
            try {
                JsonStorage.writeJsonAtomic(file, new JSONObject(), true);
                SecurityPaths.restrict(file);
            } catch (Exception e) {
                Log.e("WidgetMonitorStore", "clear failed", e);
            }
        }
    }
}
