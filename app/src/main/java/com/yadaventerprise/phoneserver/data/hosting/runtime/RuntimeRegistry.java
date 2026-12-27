package com.yadaventerprise.phoneserver.data.hosting.runtime;

import android.content.Context;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Registry of prepared runtime adapters; only verified Android-compatible ones are usable. */
public final class RuntimeRegistry {

    private static final Map<String, RuntimeAdapter> ADAPTERS = new LinkedHashMap<>();

    static {
        register(new StaticSiteAdapter());
        register(new NodeJsAdapter());
        register(new PythonAdapter());
        register(new PhpAdapter());
        register(new JavaAdapter());
        register(new GoAdapter());
        register(new RubyAdapter());
        register(new DotNetAdapter());
        register(new RustAdapter());
    }

    private RuntimeRegistry() {
    }

    public static synchronized void register(RuntimeAdapter adapter) {
        if (adapter != null && adapter.id() != null) {
            ADAPTERS.put(adapter.id(), adapter);
        }
    }

    public static RuntimeAdapter get(String id) {
        if (id == null) return null;
        return ADAPTERS.get(id.trim().toLowerCase(java.util.Locale.US));
    }

    public static List<RuntimeAdapter> all() {
        return Collections.unmodifiableList(new ArrayList<>(ADAPTERS.values()));
    }

    /** Safe JSON status snapshot for UI and admin API (no secrets, no download prompts). */
    public static JSONArray statusJson(Context context) {
        JSONArray arr = new JSONArray();
        for (RuntimeAdapter adapter : all()) {
            JSONObject item = new JSONObject();
            try {
                item.put("id", adapter.id());
                item.put("name", adapter.name());
                item.put("version", adapter.version(context));
                item.put("abiCompatibility", adapter.abiCompatibility());
                item.put("available", adapter.isAvailable(context));
                item.put("status", adapter.availabilityStatus(context));
                item.put("canInstallDependencies", adapter.canInstallDependencies());
                item.put("canBuild", adapter.canBuild());
                item.put("supportedProjectTypes", new JSONArray(adapter.supportedProjectTypes()));
                item.put("resourceRequirements", adapter.resourceRequirements());
                item.put("installationNote", adapter.installationNote());
            } catch (Exception ignored) {
            }
            arr.put(item);
        }
        return arr;
    }
}
