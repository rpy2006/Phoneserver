package com.yadaventerprise.phoneserver.data.network.tunnel;

import com.yadaventerprise.phoneserver.util.NetworkUtils;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * Best-effort Tailscale status from local network interfaces only. PhoneServer
 * does not read the Tailscale daemon state, private keys or tailnet peer list.
 */
public final class TailscaleStatus {

    private TailscaleStatus() {
    }

    /** Tailscale uses the 100.64.0.0/10 shared address space. */
    public static boolean isTailscaleAddress(String address) {
        if (!NetworkUtils.isIpLiteral(address)) return false;
        String[] parts = address.trim().split("\\.");
        if (parts.length != 4) return false; // IPv6 is not used for Tailscale node addresses
        try {
            int first = Integer.parseInt(parts[0]);
            int second = Integer.parseInt(parts[1]);
            return first == 100 && second >= 64 && second <= 127;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    public static boolean isTailscaleInterface(String name) {
        return name != null && name.toLowerCase(java.util.Locale.US).contains("tailscale");
    }

    /** Returns one entry per matching local address; never contacts the network. */
    public static List<Address> localAddresses() {
        List<Address> found = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) return found;
            while (interfaces.hasMoreElements()) {
                NetworkInterface networkInterface = interfaces.nextElement();
                String name = networkInterface.getName();
                Enumeration<InetAddress> addresses = networkInterface.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    String literal = address.getHostAddress();
                    if (isTailscaleInterface(name) || isTailscaleAddress(literal)) {
                        found.add(new Address(name, literal, isTailscaleAddress(literal)));
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return found;
    }

    public static final class Address {
        public final String interfaceName;
        public final String address;
        public final boolean tailscaleRange;

        Address(String interfaceName, String address, boolean tailscaleRange) {
            this.interfaceName = interfaceName == null ? "" : interfaceName;
            this.address = address == null ? "" : address;
            this.tailscaleRange = tailscaleRange;
        }

        @Override
        public String toString() {
            return interfaceName + " · " + address;
        }
    }

    public static List<Address> empty() {
        return Collections.emptyList();
    }
}
