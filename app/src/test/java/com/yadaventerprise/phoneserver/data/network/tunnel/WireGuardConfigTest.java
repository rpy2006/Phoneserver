package com.yadaventerprise.phoneserver.data.network.tunnel;

import static org.junit.Assert.*;

import org.junit.Test;

public class WireGuardConfigTest {

    private static final String PRIVATE = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    private static final String PUBLIC = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";

    private static String configText() {
        return "[Interface]\n"
                + "PrivateKey = " + PRIVATE + "\n"
                + "Address = 10.0.0.2/32, fd00::2/128\n"
                + "DNS = 1.1.1.1\n"
                + "MTU = 1420\n"
                + "\n[Peer]\n"
                + "PublicKey = " + PUBLIC + "\n"
                + "Endpoint = vpn.example.com:51820\n"
                + "AllowedIPs = 0.0.0.0/0, ::/0\n"
                + "PersistentKeepalive = 25\n";
    }

    @Test
    public void parsesValidConfig() {
        WireGuardConfig config = WireGuardConfig.parse(configText(), "home");
        assertEquals("home", config.name);
        assertEquals(PRIVATE, config.privateKey);
        assertEquals(1420, config.mtu);
        assertEquals(1, config.peers.size());
        assertEquals("vpn.example.com:51820", config.peers.get(0).endpoint);
        assertNull(config.validate());
    }

    @Test
    public void rejectsMissingInterface() {
        try {
            WireGuardConfig.parse("[Peer]\nPublicKey = " + PUBLIC + "\nAllowedIPs = 0.0.0.0/0\n", "x");
            fail("expected rejection");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("Interface"));
        }
    }

    @Test
    public void rejectsInvalidPrivateKey() {
        String text = configText().replace(PRIVATE, "not-a-key");
        try {
            WireGuardConfig.parse(text, "x");
            fail("expected rejection");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("private key"));
        }
    }

    @Test
    public void rejectsHostnameInAllowedIps() {
        String text = configText().replace("0.0.0.0/0", "example.com/32");
        try {
            WireGuardConfig.parse(text, "x");
            fail("expected rejection");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("allowed"));
        }
    }

    @Test
    public void rejectsBadEndpoint() {
        String text = configText().replace("vpn.example.com:51820", "vpn.example.com:70000");
        try {
            WireGuardConfig.parse(text, "x");
            fail("expected rejection");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("endpoint"));
        }
    }

    @Test
    public void exportCanRedactPrivateKey() {
        WireGuardConfig config = WireGuardConfig.parse(configText(), "home");
        String redacted = config.toText(false);
        assertFalse(redacted.contains(PRIVATE));
        assertTrue(redacted.contains("[REDACTED]"));
        String full = config.toText(true);
        assertTrue(full.contains(PRIVATE));
        assertTrue(full.contains("[Peer]"));
    }
}
