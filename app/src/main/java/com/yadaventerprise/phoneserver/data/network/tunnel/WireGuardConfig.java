package com.yadaventerprise.phoneserver.data.network.tunnel;

import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Standard WireGuard text configuration model. PhoneServer only imports,
 * validates and exports configuration for an external WireGuard client; it
 * never creates or controls a VPN interface.
 */
public class WireGuardConfig {

    private static final String KEY_PATTERN = "[A-Za-z0-9+/]{43}=";

    public String id = "";
    public String name = "";
    /** Plaintext only in memory. Stores encrypt it with the Android Keystore. */
    public String privateKey = "";
    public String address = "";
    public String dns = "";
    public int mtu;
    public final List<Peer> peers = new ArrayList<>();

    public static class Peer {
        public String publicKey = "";
        public String endpoint = "";
        public String allowedIps = "";
        public int persistentKeepalive;
        /** Plaintext only in memory; encrypted at rest. */
        public String presharedKey = "";

        public JSONObject toJson() {
            JSONObject j = new JSONObject();
            try {
                j.put("publicKey", publicKey);
                j.put("endpoint", endpoint);
                j.put("allowedIps", allowedIps);
                j.put("persistentKeepalive", persistentKeepalive);
                j.put("presharedKey", presharedKey);
            } catch (Exception ignored) {
            }
            return j;
        }

        public static Peer fromJson(JSONObject j) {
            Peer peer = new Peer();
            if (j == null) return peer;
            peer.publicKey = j.optString("publicKey", "");
            peer.endpoint = j.optString("endpoint", "");
            peer.allowedIps = j.optString("allowedIps", "");
            peer.persistentKeepalive = j.optInt("persistentKeepalive", 0);
            peer.presharedKey = j.optString("presharedKey", "");
            return peer;
        }

        public Peer copy() {
            return fromJson(toJson());
        }
    }

    /** Parses the standard INI-like WireGuard config, rejecting unsafe values. */
    public static WireGuardConfig parse(String text) {
        return parse(text, "");
    }

    /** Parses and validates with a configuration name supplied by the caller. */
    public static WireGuardConfig parse(String text, String name) {
        if (text == null || text.trim().isEmpty()) throw new IllegalArgumentException("Configuration is empty");
        WireGuardConfig config = new WireGuardConfig();
        Peer currentPeer = null;
        boolean sawInterface = false;
        for (String raw : text.split("[\\r\\n]+")) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue;
            if (line.startsWith("[") && line.endsWith("]")) {
                String section = line.substring(1, line.length() - 1).trim().toLowerCase(Locale.US);
                if ("interface".equals(section)) {
                    sawInterface = true;
                    currentPeer = null;
                } else if ("peer".equals(section)) {
                    currentPeer = new Peer();
                    config.peers.add(currentPeer);
                } else {
                    throw new IllegalArgumentException("Unsupported section: " + section);
                }
                continue;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) throw new IllegalArgumentException("Invalid configuration line");
            String key = line.substring(0, eq).trim().toLowerCase(Locale.US);
            String value = line.substring(eq + 1).trim();
            if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) {
                throw new IllegalArgumentException("Invalid value in configuration");
            }
            if (currentPeer == null) {
                switch (key) {
                    case "privatekey": config.privateKey = value; break;
                    case "address": config.address = value; break;
                    case "dns": config.dns = value; break;
                    case "mtu": config.mtu = parseInt(value, "MTU"); break;
                    case "listenport":
                    case "table":
                    case "fmark":
                    case "fwmark":
                        break; // accepted but not used by PhoneServer
                    default: break; // forward compatibility with external clients
                }
            } else {
                switch (key) {
                    case "publickey": currentPeer.publicKey = value; break;
                    case "endpoint": currentPeer.endpoint = value; break;
                    case "allowedips": currentPeer.allowedIps = value; break;
                    case "persistentkeepalive":
                        currentPeer.persistentKeepalive = parseInt(value, "PersistentKeepalive");
                        break;
                    case "presharedkey": currentPeer.presharedKey = value; break;
                    default: break;
                }
            }
        }
        if (!sawInterface) throw new IllegalArgumentException("Missing [Interface] section");
        config.name = name == null ? "" : name.trim();
        String problem = config.validate();
        if (problem != null) throw new IllegalArgumentException(problem);
        return config;
    }

    /** Returns null when valid, otherwise a short reason suitable for the UI. */
    public String validate() {
        if (name == null || name.trim().isEmpty()) return "Configuration name is required";
        if (!isKey(privateKey)) return "Interface private key is invalid";
        if (address == null || !validIpList(address, false)) return "Interface address is invalid";
        if (dns != null && !dns.isEmpty() && !validIpList(dns, false)) return "DNS address is invalid";
        if (mtu < 0 || (mtu > 0 && mtu < 1280)) return "MTU is invalid";
        if (peers.isEmpty()) return "At least one peer is required";
        for (Peer peer : peers) {
            if (!isKey(peer.publicKey)) return "Peer public key is invalid";
            if (peer.allowedIps == null || peer.allowedIps.isEmpty()
                    || !validIpList(peer.allowedIps, true)) return "Peer allowed IPs are invalid";
            if (peer.endpoint != null && !peer.endpoint.isEmpty() && !validEndpoint(peer.endpoint)) {
                return "Peer endpoint is invalid";
            }
            if (peer.persistentKeepalive < 0 || peer.persistentKeepalive > 65535) {
                return "Persistent keepalive is invalid";
            }
            if (peer.presharedKey != null && !peer.presharedKey.isEmpty()
                    && !isKey(peer.presharedKey)) return "Peer preshared key is invalid";
        }
        return null;
    }

    /** Standard WireGuard config text. Private keys are only included on request. */
    public String toText(boolean includePrivateKey) {
        StringBuilder text = new StringBuilder();
        text.append("[Interface]\n");
        text.append("PrivateKey = ").append(includePrivateKey ? privateKey : "[REDACTED]").append('\n');
        if (!address.isEmpty()) text.append("Address = ").append(address).append('\n');
        if (!dns.isEmpty()) text.append("DNS = ").append(dns).append('\n');
        if (mtu > 0) text.append("MTU = ").append(mtu).append('\n');
        for (Peer peer : peers) {
            text.append("\n[Peer]\n");
            text.append("PublicKey = ").append(peer.publicKey).append('\n');
            if (!peer.endpoint.isEmpty()) text.append("Endpoint = ").append(peer.endpoint).append('\n');
            if (!peer.allowedIps.isEmpty()) text.append("AllowedIPs = ").append(peer.allowedIps).append('\n');
            if (peer.persistentKeepalive > 0) {
                text.append("PersistentKeepalive = ").append(peer.persistentKeepalive).append('\n');
            }
            if (!peer.presharedKey.isEmpty()) text.append("PresharedKey = ").append(peer.presharedKey).append('\n');
        }
        return text.toString();
    }

    public JSONObject toJson() {
        JSONObject j = new JSONObject();
        try {
            j.put("id", id);
            j.put("name", name);
            j.put("privateKey", privateKey);
            j.put("address", address);
            j.put("dns", dns);
            j.put("mtu", mtu);
            JSONArray array = new JSONArray();
            for (Peer peer : peers) array.put(peer.toJson());
            j.put("peers", array);
        } catch (Exception ignored) {
        }
        return j;
    }

    public static WireGuardConfig fromJson(JSONObject j) {
        WireGuardConfig config = new WireGuardConfig();
        if (j == null) return config;
        config.id = j.optString("id", "");
        config.name = j.optString("name", "");
        config.privateKey = j.optString("privateKey", "");
        config.address = j.optString("address", "");
        config.dns = j.optString("dns", "");
        config.mtu = j.optInt("mtu", 0);
        JSONArray array = j.optJSONArray("peers");
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                config.peers.add(Peer.fromJson(array.optJSONObject(i)));
            }
        }
        return config;
    }

    public WireGuardConfig copy() {
        return fromJson(toJson());
    }

    private static boolean isKey(String value) {
        return value != null && value.matches(KEY_PATTERN);
    }

    private static boolean validIpList(String value, boolean cidrRequired) {
        if (value == null || value.trim().isEmpty()) return false;
        for (String item : value.split(",")) {
            String part = item.trim();
            if (part.isEmpty()) return false;
            String literal = part;
            int slash = part.indexOf('/');
            if (slash >= 0) {
                literal = part.substring(0, slash);
                int prefix;
                try {
                    prefix = Integer.parseInt(part.substring(slash + 1));
                } catch (NumberFormatException e) {
                    return false;
                }
                if (prefix < 0 || prefix > 128) return false;
            } else if (cidrRequired) {
                return false;
            }
            // "::" (all-zeroes IPv6) has no leading hex digit and is not
            // matched by NetworkUtils.isIpLiteral, but is a valid WireGuard CIDR base.
            if (!"::".equals(literal) && !NetworkUtils.isIpLiteral(literal)) return false;
        }
        return true;
    }

    private static boolean validEndpoint(String value) {
        String v = value.trim();
        if (v.isEmpty() || v.indexOf(' ') >= 0 || v.contains("://") || v.contains("/")) return false;
        int colon = v.lastIndexOf(':');
        if (colon <= 0 || colon == v.length() - 1) return false;
        String host = v.substring(0, colon);
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
            if (!NetworkUtils.isIpLiteral(host)) return false;
        } else if (host.indexOf(':') >= 0) {
            return false;
        } else if (!NetworkUtils.isIpLiteral(host) && !host.matches("[A-Za-z0-9]([A-Za-z0-9.-]{0,252})")) {
            return false;
        }
        try {
            int port = Integer.parseInt(v.substring(colon + 1));
            return port >= 1 && port <= 65535;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static int parseInt(String value, String label) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " must be a number");
        }
    }
}
