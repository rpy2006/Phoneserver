package com.yadaventerprise.phoneserver.data.watchdog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class WatchdogPolicyTest {

    @Test
    public void retryDelaysUseRequestedBackoff() {
        assertEquals(5000L, WatchdogRetryPolicy.delayForAttempt(1));
        assertEquals(15000L, WatchdogRetryPolicy.delayForAttempt(2));
        assertEquals(30000L, WatchdogRetryPolicy.delayForAttempt(3));
        assertEquals(60000L, WatchdogRetryPolicy.delayForAttempt(4));
        assertEquals(60000L, WatchdogRetryPolicy.delayForAttempt(9));
    }

    @Test
    public void retryAttemptsStopAtConfiguredLimit() {
        assertTrue(WatchdogRetryPolicy.hasAttemptsLeft(1, 4));
        assertTrue(WatchdogRetryPolicy.hasAttemptsLeft(3, 4));
        assertFalse(WatchdogRetryPolicy.hasAttemptsLeft(4, 4));
        assertFalse(WatchdogRetryPolicy.hasAttemptsLeft(1, 1));
        assertEquals(2, WatchdogRetryPolicy.nextAttempt(1, 4));
        assertEquals(-1, WatchdogRetryPolicy.nextAttempt(4, 4));
    }

    @Test
    public void healthEvaluatorRequiresRunningOnline200Response() {
        assertTrue(WatchdogHealthEvaluator.isHealthy(true, 200,
                "{\"status\":\"online\",\"server\":\"phoneserver\"}"));
        assertFalse(WatchdogHealthEvaluator.isHealthy(false, 200,
                "{\"status\":\"online\",\"server\":\"phoneserver\"}"));
        assertFalse(WatchdogHealthEvaluator.isHealthy(true, 503,
                "{\"status\":\"online\",\"server\":\"phoneserver\"}"));
        assertFalse(WatchdogHealthEvaluator.isHealthy(true, 200,
                "{\"status\":\"offline\"}"));
    }
}
