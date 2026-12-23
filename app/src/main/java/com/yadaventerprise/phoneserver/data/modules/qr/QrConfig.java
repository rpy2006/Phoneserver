package com.yadaventerprise.phoneserver.data.modules.qr;

import org.json.JSONObject;

public final class QrConfig {
    public static final int MIN_ITEMS = 10;
    public static final int MAX_ITEMS = 300;
    public boolean enabled = true;
    public int maxItems = 100;
    public int defaultSize = QrPolicy.DEFAULT_SIZE;

    public static QrConfig fromJson(JSONObject json) {
        QrConfig c = new QrConfig();
        if (json == null) return c;
        c.enabled = json.optBoolean("enabled", true);
        c.maxItems = Math.max(MIN_ITEMS, Math.min(MAX_ITEMS, json.optInt("maxItems", c.maxItems)));
        c.defaultSize = QrPolicy.clampSize(json.optInt("defaultSize", c.defaultSize));
        return c;
    }
    public JSONObject toJson() { return publicJson(); }
    public JSONObject publicJson() {
        JSONObject o = new JSONObject();
        try {
            o.put("enabled", enabled);
            o.put("maxItems", maxItems);
            o.put("defaultSize", defaultSize);
        } catch (Exception ignored) { }
        return o;
    }
    public static QrConfig copy(QrConfig source) { return fromJson(source == null ? null : source.toJson()); }
}
