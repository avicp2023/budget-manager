package com.avicp2023.budgetmanager;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** Small, deterministic calculations used by the dashboard finance insights. */
public final class FinanceInsights {
    private FinanceInsights() { }

    /** Counts elapsed days from the later of the cycle start and data baseline. */
    public static int elapsedCycleDays(LocalDate cycleStart,LocalDate dataStartDate,LocalDate today) {
        if(cycleStart==null||dataStartDate==null||today==null)
            throw new IllegalArgumentException("Cycle start, data start, and today are required");
        LocalDate effectiveStart=cycleStart.isAfter(dataStartDate)?cycleStart:dataStartDate;
        if(effectiveStart.isAfter(today))return 0;
        return Math.toIntExact(ChronoUnit.DAYS.between(effectiveStart,today)+1L);
    }

    public static long freeToSpend(long balance,long futureCommittedExpenses,
                                   long monthlyBudget,long projectedMonthExpenses) {
        long cashAvailable=balance-futureCommittedExpenses;
        long budgetAvailable=monthlyBudget>0?monthlyBudget-projectedMonthExpenses:Long.MAX_VALUE;
        return Math.max(0,Math.min(cashAvailable,budgetAvailable));
    }

    public static long projectedEndBalance(long currentBalance,long futureRecurringIncome,
                                            long futureRecurringExpenses,long averageDailyVariableSpend,
                                            int remainingDays) {
        long recurringNetChange=futureRecurringIncome-futureRecurringExpenses;
        long remainingVariableExpenses=Math.max(0,averageDailyVariableSpend)*Math.max(0,remainingDays);
        return currentBalance+recurringNetChange-remainingVariableExpenses;
    }

    /** Projects remaining non-recurring variable expenses using the exact average (in cents). */
    public static long projectedVariableExpenses(long nonRecurringExpensesToDate,
                                                 int elapsedDays,int remainingDays) {
        if(nonRecurringExpensesToDate<=0||elapsedDays<=0||remainingDays<=0)return 0;
        return BigDecimal.valueOf(nonRecurringExpensesToDate)
                .multiply(BigDecimal.valueOf(remainingDays))
                .divide(BigDecimal.valueOf(elapsedDays),0,RoundingMode.HALF_UP)
                .longValue();
    }

    /** Forecasts only known recurring instructions, keeping estimates out of this figure. */
    public static long projectedBalanceFromRecurring(long currentBalance,
                                                      long futureRecurringIncome,
                                                      long futureRecurringExpenses) {
        return currentBalance+futureRecurringIncome-futureRecurringExpenses;
    }

    /**
     * Forecasts the end-of-cycle balance from the cycle opening balance,
     * posted transactions in the cycle, and future unposted recurring items.
     * Posted transactions are included once; do not add them to currentBalance again.
     */
    public static long projectedBalanceFromCycle(long openingBalance,
                                                  long actualIncome,
                                                  long actualExpenses,
                                                  long futureRecurringIncome,
                                                  long futureRecurringExpenses) {
        return projectedBalanceFromCycle(openingBalance,actualIncome,actualExpenses,
                futureRecurringIncome,futureRecurringExpenses,0,0);
    }

    /** Adds future transactions entered manually, separately from unposted recurring instructions. */
    public static long projectedBalanceFromCycle(long openingBalance,
                                                  long actualIncome,
                                                  long actualExpenses,
                                                  long futureRecurringIncome,
                                                  long futureRecurringExpenses,
                                                  long futureEnteredIncome,
                                                  long futureEnteredExpenses) {
        return openingBalance+actualIncome-actualExpenses+
                futureRecurringIncome-futureRecurringExpenses+
                futureEnteredIncome-futureEnteredExpenses;
    }

    /** Transparent month-end formula: balance + future income - future expenses - variable estimate. */
    public static long projectedEndBalanceWithVariableExpenses(long currentBalance,
                                                               long futureRecurringIncome,
                                                               long futureRecurringExpenses,
                                                               long remainingVariableExpenses) {
        return currentBalance+futureRecurringIncome-futureRecurringExpenses-
                Math.max(0,remainingVariableExpenses);
    }

    public static int budgetUsagePercent(long used,long budget) {
        if(budget<=0)return 0;
        return (int)Math.min(Integer.MAX_VALUE,Math.max(0,Math.round(used*100.0/budget)));
    }

    public static boolean isOverBudget(long used,long budget) {
        return budget>0&&used>budget;
    }

    public static boolean isExactlyAtBudget(long used,long budget) {
        return budget>0&&used==budget;
    }

    public static boolean hasReachedBudgetPercent(long used,long budget,double percent) {
        return budget>0&&percent>=0&&used*100.0>=budget*percent;
    }

    /** A reconciled breakdown: entered through today + future-dated entries + unposted recurring. */
    public static final class PeriodBreakdown {
        public final long recordedThroughToday;
        public final long enteredForFutureDates;
        public final long unpostedRecurring;
        public final long total;

        private PeriodBreakdown(long recorded,long futureEntered,long recurring) {
            if(recorded<0||futureEntered<0||recurring<0)
                throw new IllegalArgumentException("Period components cannot be negative");
            this.recordedThroughToday=recorded;
            this.enteredForFutureDates=futureEntered;
            this.unpostedRecurring=recurring;
            this.total=Math.addExact(Math.addExact(recorded,futureEntered),recurring);
        }
    }

    public static PeriodBreakdown periodBreakdown(long recorded,long futureEntered,long recurring) {
        return new PeriodBreakdown(recorded,futureEntered,recurring);
    }

    public static PeriodBreakdown combinePeriodBreakdowns(PeriodBreakdown first,PeriodBreakdown second) {
        if(first==null||second==null)throw new IllegalArgumentException("Both period breakdowns are required");
        return periodBreakdown(
                Math.addExact(first.recordedThroughToday,second.recordedThroughToday),
                Math.addExact(first.enteredForFutureDates,second.enteredForFutureDates),
                Math.addExact(first.unpostedRecurring,second.unpostedRecurring));
    }
}
