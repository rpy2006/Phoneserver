package com.yadaventerprise.phoneserver.data.security;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.file.Files;
import org.junit.Test;

public class IpBlockStoreTest {

    @Test
    public void blocksExactIp() throws Exception {
        File f = Files.createTempFile("iprules", ".json").toFile();
        f.delete();
        IpBlockStore store = new IpBlockStore(f);
        store.block("203.0.113.5", "bad", 0L, "test");
        assertTrue(store.isBlocked("203.0.113.5"));
        assertFalse(store.isBlocked("203.0.113.6"));
    }

    @Test
    public void temporaryRulesExpire() throws Exception {
        File f = Files.createTempFile("iprules", ".json").toFile();
        f.delete();
        IpBlockStore store = new IpBlockStore(f);
        store.block("203.0.113.7", "temporary", 100L, "test");
        assertTrue(store.isBlocked("203.0.113.7"));
        Thread.sleep(250L);
        assertFalse(store.isBlocked("203.0.113.7"));
    }

    @Test
    public void allowRuleOverridesBlock() throws Exception {
        File f = Files.createTempFile("iprules", ".json").toFile();
        f.delete();
        IpBlockStore store = new IpBlockStore(f);
        store.addRule("10.0.0.0/24", IpBlockStore.ACTION_BLOCK, "subnet", 0, "test");
        assertTrue(store.isBlocked("10.0.0.5"));
        store.addRule("10.0.0.5", IpBlockStore.ACTION_ALLOW, "trusted", 0, "test");
        assertFalse(store.isBlocked("10.0.0.5"));
        assertTrue(store.isBlocked("10.0.0.6"));
    }

    @Test
    public void cidrMatchesIpv4() {
        assertTrue(IpBlockStore.matches("192.168.1.0/24", "192.168.1.42"));
        assertFalse(IpBlockStore.matches("192.168.1.0/24", "192.168.2.1"));
        assertTrue(IpBlockStore.isValidRule("10.0.0.0/8"));
        assertFalse(IpBlockStore.isValidRule("10.0.0.0/33"));
        assertFalse(IpBlockStore.isValidRule("999.0.0.1"));
    }

    @Test
    public void loopbackCannotBeBlocked() throws Exception {
        File f = Files.createTempFile("iprules", ".json").toFile();
        f.delete();
        IpBlockStore store = new IpBlockStore(f);
        store.block("127.0.0.1", "nope", 0, "test");
        assertFalse(store.isBlocked("127.0.0.1"));
        assertTrue(IpBlockStore.matchesLoopback("127.0.0.0/8"));
    }
}
