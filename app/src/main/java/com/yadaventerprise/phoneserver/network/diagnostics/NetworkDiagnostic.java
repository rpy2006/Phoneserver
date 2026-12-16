package com.yadaventerprise.phoneserver.network.diagnostics;

import org.json.JSONObject;

/** One observed diagnostic result. Never contains credentials or response bodies. */
public final class NetworkDiagnostic {

    public static final String STATUS_PASS = "pass";
    public static final String STATUS_FAIL = "fail";
    public static final String STATUS_ERROR = "error";

    public final String type;
    public final String target;
    public final long checkedAtMillis;
    public String status = STATUS_ERROR;
    public String detail = "";
    public String error = "";
    public long durationMillis;

    public NetworkDiagnostic(String type, String target) {
        this.type = type == null ? "" : type;
        this.target = target == null ? "" : target;
        this.checkedAtMillis = System.currentTimeMillis();
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("type", type);
            json.put("target", target);
            json.put("status", status);
            json.put("detail", detail);
            json.put("error", error);
            json.put("durationMillis", durationMillis);
            json.put("checkedAt", checkedAtMillis);
        } catch (Exception ignored) {
        }
        return json;
    }
}
