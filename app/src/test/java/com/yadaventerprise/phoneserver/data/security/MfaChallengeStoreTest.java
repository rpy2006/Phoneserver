package com.yadaventerprise.phoneserver.data.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class MfaChallengeStoreTest {

    private MfaChallengeStore store;

    @Before
    public void setUp() {
        store = MfaChallengeStore.get();
        store.clear();
    }

    @After
    public void tearDown() {
        MfaChallengeStore.reset();
    }

    @Test
    public void challengeIsBoundToSubjectAndIp() {
        String id = store.create("remote:u1", "10.0.0.2", 1_000L);
        assertEquals(MfaChallengeStore.Status.OK,
                store.peek(id, "remote:u1", "10.0.0.2", 1_100L));
        assertEquals(MfaChallengeStore.Status.WRONG_CONTEXT,
                store.peek(id, "remote:u2", "10.0.0.2", 1_100L));
        assertEquals(MfaChallengeStore.Status.NOT_FOUND,
                store.peek(id, "remote:u1", "10.0.0.2", 1_100L));
    }

    @Test
    public void challengeExpiresAndIsSingleUse() {
        String id = store.create("admin:local", "10.0.0.3", 1_000L);
        assertTrue(store.consume(id));
        assertFalse(store.consume(id));
        assertEquals(MfaChallengeStore.Status.NOT_FOUND,
                store.peek(id, "admin:local", "10.0.0.3", 1_100L));

        String stale = store.create("admin:local", "10.0.0.3", 1_000L);
        assertEquals(MfaChallengeStore.Status.EXPIRED,
                store.peek(stale, "admin:local", "10.0.0.3", 1_000L + MfaChallengeStore.TTL_MS + 1));
    }

    @Test
    public void challengeAttemptCapIsEnforced() {
        String id = store.create("admin:local", "10.0.0.4", 1_000L);
        store.recordFailure(id);
        store.recordFailure(id);
        assertEquals(MfaChallengeStore.Status.OK,
                store.peek(id, "admin:local", "10.0.0.4", 1_100L));
        store.recordFailure(id);
        assertEquals(MfaChallengeStore.Status.TOO_MANY_ATTEMPTS,
                store.peek(id, "admin:local", "10.0.0.4", 1_100L));
    }
}
