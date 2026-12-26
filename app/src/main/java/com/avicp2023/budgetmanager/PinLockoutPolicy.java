package com.avicp2023.budgetmanager;
/** Escalating PIN lockout policy after repeated failures. */
public final class PinLockoutPolicy {
    private PinLockoutPolicy() { }
    public static final long MAX_LOCKOUT_DURATION_MILLIS=15L*60_000L;

    /** From failure five: 30s, 60s, 120s ... capped at 15m. */
    public static long lockoutDurationMillis(int failures) {
        if(failures<5)return 0L;
        int exponent=Math.min(failures-5,5);
        return Math.min(30_000L*(1L<<exponent),MAX_LOCKOUT_DURATION_MILLIS);
    }

    /** True when the saved elapsed-time deadline belongs to a previous boot. */
    public static boolean rebootDetected(long nowElapsed,long lockedUntilElapsed,
                                         int savedBootCount,int currentBootCount) {
        if(lockedUntilElapsed<=0L)return false;
        if(savedBootCount>=0&&currentBootCount>=0)
            return savedBootCount!=currentBootCount;
        // An active lockout can never legitimately have more than 15 minutes
        // remaining. A much larger delta means elapsedRealtime has reset.
        return lockedUntilElapsed-nowElapsed>MAX_LOCKOUT_DURATION_MILLIS;
    }

    /** A stored start timestamp detects even a quick reboot with a short remaining lockout. */
    public static boolean rebootDetected(long nowElapsed,long lockedUntilElapsed,
                                         long lockoutStartedElapsed,
                                         int savedBootCount,int currentBootCount) {
        if(lockedUntilElapsed<=0L)return false;
        if(savedBootCount>=0&&currentBootCount>=0)
            return savedBootCount!=currentBootCount;
        if(lockoutStartedElapsed>0L&&nowElapsed<lockoutStartedElapsed)return true;
        // Fallback for lockouts saved by older app versions before the start timestamp existed.
        return lockedUntilElapsed-nowElapsed>MAX_LOCKOUT_DURATION_MILLIS;
    }

    /** Remaining duration based on monotonic elapsed time. */
    public static long remainingMillis(long nowElapsed,long lockedUntilElapsed,
                                        int savedBootCount,int currentBootCount,long durationMillis) {
        return remainingMillis(nowElapsed,lockedUntilElapsed,0L,
                savedBootCount,currentBootCount,durationMillis);
    }

    public static long remainingMillis(long nowElapsed,long lockedUntilElapsed,
                                        long lockoutStartedElapsed,
                                        int savedBootCount,int currentBootCount,long durationMillis) {
        if(lockedUntilElapsed<=0L)return 0L;
        if(rebootDetected(nowElapsed,lockedUntilElapsed,lockoutStartedElapsed,
                savedBootCount,currentBootCount)) {
            long restart=durationMillis>0L?durationMillis:MAX_LOCKOUT_DURATION_MILLIS;
            return Math.min(restart,MAX_LOCKOUT_DURATION_MILLIS);
        }
        return Math.max(0L,Math.min(lockedUntilElapsed-nowElapsed,MAX_LOCKOUT_DURATION_MILLIS));
    }
}
