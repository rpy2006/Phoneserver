package com.yadaventerprise.phoneserver.data.network;

import com.yadaventerprise.phoneserver.data.remote.RemoteSettings;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfig;
import java.util.UUID;
import org.json.JSONObject;

/** Named snapshot of network-related PhoneServer settings. */
public class NetworkProfile {
    public static final String TYPE_LAN = "lan";
    public static final String TYPE_REMOTE = "remote";
    public static final String TYPE_PRIVATE_TUNNEL = "private_tunnel";
    public static final String TYPE_CUSTOM = "custom";

    public String id = UUID.randomUUID().toString();
    public String name = "";
    public String type = TYPE_CUSTOM;
    public long createdAt;
    public long updatedAt;

    public RemoteSettings remoteSettings = new RemoteSettings();
    public HttpsConfig httpsConfig = new HttpsConfig();
    public boolean allowRemoteFileAccess;
    public BandwidthSettings bandwidth = new BandwidthSettings();

    public NetworkProfile copy() {
        NetworkProfile p = fromJson(toJson());
        return p;
    }

    public JSONObject toJson() {
        JSONObject json = new JSONObject();
        try {
            json.put("id", id);
            json.put("name", name == null ? "" : name);
            json.put("type", type == null ? TYPE_CUSTOM : type);
            json.put("createdAt", createdAt);
            json.put("updatedAt", updatedAt);
            json.put("remoteSettings", remoteSettings == null ? new RemoteSettings().toJson() : remoteSettings.toJson());
            json.put("httpsConfig", httpsConfig == null ? new HttpsConfig().toJson() : httpsConfig.toJson());
            json.put("allowRemoteFileAccess", allowRemoteFileAccess);
            json.put("bandwidth", bandwidth == null ? new BandwidthSettings().toJson() : bandwidth.toJson());
        } catch (Exception ignored) {
        }
        return json;
    }

    public static NetworkProfile fromJson(JSONObject json) {
        NetworkProfile p = new NetworkProfile();
        if (json == null) return p;
        p.id = json.optString("id", p.id);
        p.name = json.optString("name", "");
        p.type = normalizeType(json.optString("type", TYPE_CUSTOM));
        p.createdAt = json.optLong("createdAt", 0);
        p.updatedAt = json.optLong("updatedAt", 0);
        JSONObject rs = json.optJSONObject("remoteSettings");
        p.remoteSettings = rs == null ? new RemoteSettings() : RemoteSettings.fromJson(rs);
        JSONObject hc = json.optJSONObject("httpsConfig");
        p.httpsConfig = hc == null ? new HttpsConfig() : HttpsConfig.fromJson(hc);
        p.allowRemoteFileAccess = json.optBoolean("allowRemoteFileAccess", false);
        p.bandwidth = BandwidthSettings.fromJson(json.optJSONObject("bandwidth"));
        if (p.name == null || p.name.trim().isEmpty()) p.name = defaultName(p.type);
        return p;
    }

    public static String normalizeType(String type) {
        if (TYPE_LAN.equals(type) || TYPE_REMOTE.equals(type)
                || TYPE_PRIVATE_TUNNEL.equals(type) || TYPE_CUSTOM.equals(type)) return type;
        return TYPE_CUSTOM;
    }

    public static String defaultName(String type) {
        String t = normalizeType(type);
        if (TYPE_LAN.equals(t)) return "LAN";
        if (TYPE_REMOTE.equals(t)) return "Remote";
        if (TYPE_PRIVATE_TUNNEL.equals(t)) return "Private tunnel";
        return "Custom";
    }

    public static NetworkProfile preset(String type) {
        NetworkProfile p = new NetworkProfile();
        p.type = normalizeType(type);
        p.name = defaultName(p.type);
        long now = System.currentTimeMillis();
        p.createdAt = now;
        p.updatedAt = now;

        RemoteSettings rs = new RemoteSettings();
        HttpsConfig https = new HttpsConfig();
        boolean allowFiles = false;
        BandwidthSettings bw = new BandwidthSettings();

        if (TYPE_LAN.equals(p.type)) {
            rs.enabled = false;
            rs.requireHttps = true;
            rs.allowRemoteFiles = false;
            rs.allowServerControl = false;
            rs.allowPairing = false;
            https.enabled = false;
            allowFiles = false; // local browser on same device still works; remote file API stays off
        } else if (TYPE_REMOTE.equals(p.type)) {
            rs.enabled = true;
            rs.requireHttps = true;
            rs.allowRemoteFiles = false;
            rs.allowServerControl = false;
            rs.allowPairing = true;
            https.enabled = true;
            allowFiles = false;
        } else if (TYPE_PRIVATE_TUNNEL.equals(p.type)) {
            rs.enabled = true;
            rs.requireHttps = true;
            rs.allowRemoteFiles = false;
            rs.allowServerControl = false;
            rs.allowPairing = true;
            https.enabled = true;
            allowFiles = false;
            // Tunnel setup is external/manual; profile only keeps remote access constrained.
        } else {
            // custom starts from safe defaults
            rs.enabled = false;
            rs.requireHttps = true;
            https.enabled = false;
        }
        p.remoteSettings = rs;
        p.httpsConfig = https;
        p.allowRemoteFileAccess = allowFiles;
        p.bandwidth = bw;
        return p;
    }

    public String validate() {
        if (name == null || name.trim().isEmpty()) return "Profile name is required";
        if (remoteSettings == null) return "Remote settings are missing";
        if (httpsConfig == null) return "HTTPS config is missing";
        if (bandwidth == null) return "Bandwidth settings are missing";
        // Safety: remote management must not be enabled without HTTPS requirement.
        if (remoteSettings.enabled && !remoteSettings.requireHttps) {
            return "Remote management requires HTTPS to be required";
        }
        // If remote management is enabled, HTTPS must be configured/enabled for safe use.
        if (remoteSettings.enabled && !httpsConfig.enabled) {
            return "Enable HTTPS before enabling remote management";
        }
        if (httpsConfig.port < 1024 || httpsConfig.port > 65535) return "HTTPS port must be between 1024 and 65535";
        if (bandwidth.downloadKbps < 0 || bandwidth.uploadKbps < 0) return "Bandwidth limits must be zero or positive";
        return null;
    }
}
