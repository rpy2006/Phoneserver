package com.yadaventerprise.phoneserver.util;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

public class NetworkUtils {

    /** Kind of a discovered address. Values are stable for JSON/UI consumers. */
    public static final String KIND_LOOPBACK = "loopback";
    public static final String KIND_PRIVATE = "private";
    public static final String KIND_LINK_LOCAL = "link-local";
    public static final String KIND_PUBLIC = "public";

    /** One address found on an active network interface. */
    public static final class AddressInfo {
        public final String interfaceName;
        public final String address;
        public final String family;
        public final String kind;

        public AddressInfo(String interfaceName, String address, String family, String kind) {
            this.interfaceName = interfaceName == null ? "" : interfaceName;
            this.address = address == null ? "" : address;
            this.family = family == null ? "" : family;
            this.kind = kind == null ? KIND_PUBLIC : kind;
        }
    }

    /**
     * Returns the phone's reachable LAN IPv4 address on Wi-Fi/hotspot, or null
     * if none is available. Loopback, wildcard (0.0.0.0), link-local and
     * multicast addresses are never returned for LAN access.
     */
    public static String getLocalIpAddress() {
        List<AddressInfo> addresses = getNetworkAddresses();
        // Prefer Wi-Fi / hotspot / Ethernet LAN interfaces over cellular data.
        for (AddressInfo info : addresses) {
            if ("ipv4".equals(info.family) && isReachableLanAddress(info.address)
                    && isLanInterface(info.interfaceName)) {
                return info.address;
            }
        }
        for (AddressInfo info : addresses) {
            if ("ipv4".equals(info.family) && isReachableLanAddress(info.address)) {
                return info.address;
            }
        }
        return null;
    }

    private static boolean isLanInterface(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(java.util.Locale.US);
        if (lower.contains("rmnet") || lower.contains("ccmni") || lower.contains("pdp_ip")
                || lower.contains("mobile")) return false;
        return lower.contains("wlan") || lower.contains("wifi") || lower.contains("ap")
                || lower.contains("eth") || lower.contains("usb") || lower.contains("net");
    }

    /** True for a usable, reachable IPv4 LAN address suitable for browser URLs. */
    public static boolean isReachableLanAddress(String address) {
        if (address == null) return false;
        String value = address.trim();
        if (!value.matches("[0-9]+(\\.[0-9]+){3}")) return false;
        try {
            InetAddress parsed = InetAddress.getByName(value);
            if (!(parsed instanceof Inet4Address)) return false;
            if (parsed.isLoopbackAddress() || parsed.isLinkLocalAddress()
                    || parsed.isAnyLocalAddress() || parsed.isMulticastAddress()) return false;
            return !value.startsWith("0.") && !value.startsWith("127.")
                    && !value.startsWith("169.254.");
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Lists unicast addresses on active, non-loopback interfaces. The result is
     * ordered by interface name so the UI and API do not reshuffle on every
     * refresh.
     */
    public static List<AddressInfo> getNetworkAddresses() {
        List<AddressInfo> result = new ArrayList<>();
        try {
            List<NetworkInterface> interfaces = Collections.list(NetworkInterface.getNetworkInterfaces());
            Collections.sort(interfaces, (a, b) -> {
                String left = a.getName() == null ? "" : a.getName();
                String right = b.getName() == null ? "" : b.getName();
                return left.compareTo(right);
            });
            for (NetworkInterface intf : interfaces) {
                if (!intf.isUp() || intf.isLoopback()) continue;
                Enumeration<InetAddress> addrs = intf.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr.isLoopbackAddress() || addr.isMulticastAddress()) continue;
                    String family = addr instanceof Inet4Address ? "ipv4" : "ipv6";
                    result.add(new AddressInfo(intf.getName(), addr.getHostAddress(), family, classify(addr)));
                }
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    /** True for an IPv4 or IPv6 literal. Hostnames are deliberately not resolved here. */
    public static boolean isIpLiteral(String value) {
        if (value == null || value.isEmpty()) return false;
        String host = value.trim();
        if (host.matches("[0-9]+(\\.[0-9]+){3}")) return true;
        return host.indexOf(':') > 0 && host.matches("[0-9a-fA-F:.]+");
    }

    /**
     * Classifies an address as loopback, private, link-local or public. This is
     * informational only: a private address can still be reachable through a
     * tunnel or port forward, and a public address is not guaranteed to reach
     * this device.
     */
    public static String classify(InetAddress address) {
        if (address == null) return KIND_PUBLIC;
        if (address.isLoopbackAddress()) return KIND_LOOPBACK;
        if (address.isLinkLocalAddress()) return KIND_LINK_LOCAL;
        byte[] bytes = address.getAddress();
        if (bytes == null) return KIND_PUBLIC;
        if (bytes.length == 4) {
            int first = bytes[0] & 0xff;
            int second = bytes[1] & 0xff;
            if (first == 10
                    || (first == 172 && second >= 16 && second <= 31)
                    || (first == 192 && second == 168)) {
                return KIND_PRIVATE;
            }
            return KIND_PUBLIC;
        }
        if (bytes.length == 16) {
            // fc00::/7 unique-local addresses are the IPv6 equivalent of RFC 1918.
            if ((bytes[0] & 0xfe) == 0xfc) return KIND_PRIVATE;
            // fec0::/10 legacy site-local addresses are not globally routable.
            if (bytes[0] == (byte) 0xfe && (bytes[1] & 0xc0) == 0xc0) return KIND_PRIVATE;
        }
        return KIND_PUBLIC;
    }
}
