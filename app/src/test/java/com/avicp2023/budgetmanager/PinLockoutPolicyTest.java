package com.avicp2023.budgetmanager;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
public class PinLockoutPolicyTest {
    @Test public void noLockoutBeforeFiveFailures() {
        assertEquals(0L,PinLockoutPolicy.lockoutDurationMillis(0));
        assertEquals(0L,PinLockoutPolicy.lockoutDurationMillis(4));
    }
    @Test public void delayDoublesAndCapsAtFifteenMinutes() {
        assertEquals(30_000L,PinLockoutPolicy.lockoutDurationMillis(5));
        assertEquals(60_000L,PinLockoutPolicy.lockoutDurationMillis(6));
        assertEquals(120_000L,PinLockoutPolicy.lockoutDurationMillis(7));
        assertEquals(15L*60_000L,PinLockoutPolicy.lockoutDurationMillis(10));
        assertEquals(15L*60_000L,PinLockoutPolicy.lockoutDurationMillis(20));
    }
}
