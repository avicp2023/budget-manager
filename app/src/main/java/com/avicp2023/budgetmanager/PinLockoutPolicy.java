package com.avicp2023.budgetmanager;
/** Escalating PIN lockout policy after repeated failures. */
public final class PinLockoutPolicy {
    private PinLockoutPolicy() { }
    /** From failure five: 30s, 60s, 120s ... capped at 15m. */
    public static long lockoutDurationMillis(int failures) {
        if(failures<5)return 0L;
        int exponent=Math.min(failures-5,5);
        return Math.min(30_000L*(1L<<exponent),15L*60_000L);
    }
}
