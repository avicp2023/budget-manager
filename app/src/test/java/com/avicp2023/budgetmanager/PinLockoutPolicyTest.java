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

    @Test public void remainingLockoutUsesMonotonicTime() {
        assertEquals(20_000L,PinLockoutPolicy.remainingMillis(10_000L,30_000L,7,7,30_000L));
        assertEquals(0L,PinLockoutPolicy.remainingMillis(30_000L,30_000L,7,7,30_000L));
    }

    @Test public void rebootRestartsSavedLockoutDuration() {
        assertEquals(60_000L,PinLockoutPolicy.remainingMillis(5_000L,45_000L,7,8,60_000L));
    }

    @Test public void missingBootCounterStillUsesMonotonicDeadline() {
        assertEquals(25_000L,PinLockoutPolicy.remainingMillis(5_000L,30_000L,-1,-1,30_000L));
    }
    @Test public void missingBootCounterDetectsElapsedRealtimeReset() {
        assertEquals(60_000L,PinLockoutPolicy.remainingMillis(
                5_000L,86_405_000L,-1,-1,60_000L));
        assertEquals(true,PinLockoutPolicy.rebootDetected(
                5_000L,86_405_000L,-1,-1));
    }

    @Test public void missingBootCounterDetectsQuickRebootFromStartTimestamp() {
        assertEquals(true,PinLockoutPolicy.rebootDetected(
                5_000L,45_000L,120_000L,-1,-1));
        assertEquals(60_000L,PinLockoutPolicy.remainingMillis(
                5_000L,45_000L,120_000L,-1,-1,60_000L));
    }

    @Test public void startTimestampDoesNotCauseFalseRebootDetection() {
        assertEquals(false,PinLockoutPolicy.rebootDetected(
                130_000L,160_000L,120_000L,-1,-1));
        assertEquals(30_000L,PinLockoutPolicy.remainingMillis(
                130_000L,160_000L,120_000L,-1,-1,30_000L));
    }

    @Test public void missingBootCounterDoesNotRestartNormalActiveLockout() {
        assertEquals(25_000L,PinLockoutPolicy.remainingMillis(
                5_000L,30_000L,-1,-1,30_000L));
        assertEquals(false,PinLockoutPolicy.rebootDetected(
                5_000L,30_000L,-1,-1));
    }

}
