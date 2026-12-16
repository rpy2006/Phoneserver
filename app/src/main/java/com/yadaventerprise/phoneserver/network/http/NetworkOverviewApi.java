package com.yadaventerprise.phoneserver.network.http;

import android.content.Context;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettings;
import com.yadaventerprise.phoneserver.data.remote.RemoteSettingsStore;
import com.yadaventerprise.phoneserver.data.storage.ContentStore;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfig;
import com.yadaventerprise.phoneserver.network.tls.HttpsConfigStore;
import com.yadaventerprise.phoneserver.network.tls.TlsCertificateStore;
import com.yadaventerprise.phoneserver.network.tls.TlsIdentity;
import com.yadaventerprise.phoneserver.service.ServerService;
import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.net.InetAddress;
import java.net.URI;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Read-only overview of the PhoneServer network listeners. It is intentionally
 * part of the authenticated {@link DataApi} surface: it exposes configuration
 * details that must not be available to anonymous LAN clients.
 */
public final class NetworkOverviewApi {

    private NetworkOverviewApi() {
    }

    /** Collects the live listener/address state into a JSON response. */
    public static JSONObject overviewJson(Context context) throws Exception {
        String localIp = NetworkUtils.getLocalIpAddress();
        HttpsConfig https = HttpsConfigStore.get(context).get();
        RemoteSettings remote = RemoteSettingsStore.get(context).get();
        boolean httpRunning = ServerService.isServerRunning();
        boolean httpsRunning = ServerService.isHttpsRunning() && https.enabled;
        TlsIdentity identity = TlsCertificateStore.get(context).load();

        JSONObject root = new JSONObject();
        JSONObject listeners = new JSONObject();
        JSONObject http = new JSONObject();
        http.put("running", httpRunning);
        http.put("port", ServerService.PORT);
        http.put("localUrl", "http://" + (localIp == null ? "localhost" : localIp)
                + ":" + ServerService.PORT);
        http.put("remoteFileAccessEnabled", ContentStore.getAllowRemoteAccess(context));
        listeners.put("http", http);

        JSONObject secure = new JSONObject();
        secure.put("running", httpsRunning);
        secure.put("enabledInConfig", https.enabled);
        secure.put("port", https.port);
        secure.put("publicUrl", https.publicUrl == null ? "" : https.publicUrl);
        secure.put("publicAddressKind", publicAddressKind(https.publicUrl));
        secure.put("certificateAvailable", identity != null);
        secure.put("certificateFingerprint", identity == null || identity.fingerprint == null
                ? "" : identity.fingerprint);
        secure.put("localUrl", "https://" + (localIp == null ? "localhost" : localIp)
                + ":" + https.port);
        listeners.put("https", secure);
        root.put("listeners", listeners);

        JSONArray addresses = new JSONArray();
        for (NetworkUtils.AddressInfo info : NetworkUtils.getNetworkAddresses()) {
            JSONObject address = new JSONObject();
            address.put("interface", info.interfaceName);
            address.put("address", info.address);
            address.put("family", info.family);
            address.put("kind", info.kind);
            addresses.put(address);
        }
        root.put("addresses", addresses);
        root.put("localAddress", localIp == null ? JSONObject.NULL : localIp);
        root.put("publicAddress", https.publicUrl == null || https.publicUrl.trim().isEmpty()
                ? JSONObject.NULL : https.publicUrl);
        root.put("uptimeMillis", ServerService.getUptimeMillis());

        JSONObject remoteAccess = new JSONObject();
        remoteAccess.put("enabled", remote.enabled);
        remoteAccess.put("requireHttps", remote.requireHttps);
        remoteAccess.put("allowPairing", remote.allowPairing);
        remoteAccess.put("allowRemoteFiles", remote.allowRemoteFiles);
        remoteAccess.put("allowServerControl", remote.allowServerControl);
        remoteAccess.put("sessionTtlMinutes", remote.sessionTtlMinutes);
        remoteAccess.put("deviceSessionTtlDays", remote.deviceSessionTtlDays);
        remoteAccess.put("pairingTtlMinutes", remote.pairingTtlMinutes);
        remoteAccess.put("safeForPublicUse", remote.enabled && remote.requireHttps && https.enabled);
        root.put("remoteAccess", remoteAccess);
        return root;
    }

    /**
     * Returns the kind of the configured HTTPS origin when it is an IP literal.
     * Hostnames are reported as "hostname" without a DNS lookup, so an overview
     * refresh can never block on network name resolution.
     */
    static String publicAddressKind(String publicUrl) {
        if (publicUrl == null || publicUrl.trim().isEmpty()) return "none";
        try {
            String host = new URI(publicUrl).getHost();
            if (host == null || host.isEmpty()) return "hostname";
            if (!host.contains(":") && !host.matches("[0-9.]+")) return "hostname";
            return NetworkUtils.classify(InetAddress.getByName(host));
        } catch (Exception e) {
            return "hostname";
        }
    }
}
