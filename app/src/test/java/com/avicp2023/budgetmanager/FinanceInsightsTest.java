package com.avicp2023.budgetmanager;

import org.junit.Test;
import java.time.LocalDate;
import static org.junit.Assert.assertEquals;

public class FinanceInsightsTest {
    @Test public void freeToSpendIsLimitedByCashAndBudget() {
        assertEquals(25000,FinanceInsights.freeToSpend(80000,10000,60000,35000));
    }

    @Test public void freeToSpendNeverGoesBelowZero() {
        assertEquals(0,FinanceInsights.freeToSpend(-5000,1000,0,0));
        assertEquals(0,FinanceInsights.freeToSpend(10000,12000,0,0));
    }

    @Test public void monthEndForecastIncludesRecurringAndVariableCosts() {
        assertEquals(73000,FinanceInsights.projectedEndBalance(100000,20000,15000,4000,8));
    }

    @Test public void futureRecurringIncomeIncreasesProjectedBalance() {
        assertEquals(150000,FinanceInsights.projectedEndBalance(100000,50000,0,0,10));
    }

    @Test public void futureRecurringExpensesDecreaseProjectedBalance() {
        assertEquals(70000,FinanceInsights.projectedEndBalance(100000,0,30000,0,10));
    }

    @Test public void projectedBalanceAddsIncomeAndSubtractsExpenses() {
        assertEquals(118000,FinanceInsights.projectedEndBalance(100000,25000,5000,200,10));
    }

    @Test public void elapsedCycleDaysStartAtLaterOfCycleAndDataBaseline() {
        assertEquals(6,FinanceInsights.elapsedCycleDays(LocalDate.of(2026,12,15),LocalDate.of(2026,12,20),LocalDate.of(2026,12,25)));
        assertEquals(11,FinanceInsights.elapsedCycleDays(LocalDate.of(2026,12,15),LocalDate.of(2026,12,10),LocalDate.of(2026,12,25)));
        assertEquals(0,FinanceInsights.elapsedCycleDays(LocalDate.of(2026,12,15),LocalDate.of(2026,12,26),LocalDate.of(2026,12,25)));
    }

    @Test public void variableExpenseForecastUsesExactAverageAndRemainingDays() {
        assertEquals(1603371,FinanceInsights.projectedVariableExpenses(1185100,17,23));
    }

    @Test public void recurringForecastExcludesVariableExpenseEstimates() {
        assertEquals(105000,FinanceInsights.projectedBalanceFromRecurring(100000,20000,15000));
    }

    @Test public void cycleForecastIncludesPostedTransactionsAndFutureRecurringOnce() {
        assertEquals(113000,FinanceInsights.projectedBalanceFromCycle(
                80000,30000,12000,20000,5000));
    }

    @Test public void cycleForecastMatchesCurrentBalancePlusOnlyFutureRecurring() {
        long openingBalance=80000;
        long actualIncome=30000;
        long actualExpenses=12000;
        long currentBalance=openingBalance+actualIncome-actualExpenses;
        long forecast=FinanceInsights.projectedBalanceFromCycle(
                openingBalance,actualIncome,actualExpenses,20000,5000);
        assertEquals(currentBalance+20000-5000,forecast);
    }

    @Test public void variableEstimateIsAppliedOnlyInSeparateCombinedScenario() {
        long recurringOnly=FinanceInsights.projectedBalanceFromRecurring(100000,20000,15000);
        assertEquals(95000,FinanceInsights.projectedEndBalanceWithVariableExpenses(
                recurringOnly,0,0,10000));
    }

    @Test public void endBalanceForecastBreakdownMatchesDisplayedComponents() {
        assertEquals(-2234194,FinanceInsights.projectedEndBalanceWithVariableExpenses(
                -978670,1373700,1004300,1624924));
    }

    @Test public void variableForecastIsZeroWhenNoDaysRemainOrNoSpendRecorded() {
        assertEquals(0,FinanceInsights.projectedVariableExpenses(10000,10,0));
        assertEquals(0,FinanceInsights.projectedVariableExpenses(0,10,10));
    }

    @Test public void budgetUsageShowsValuesAboveOneHundredPercent() {
        assertEquals(80,FinanceInsights.budgetUsagePercent(80000,100000));
        assertEquals(120,FinanceInsights.budgetUsagePercent(120000,100000));
        assertEquals(0,FinanceInsights.budgetUsagePercent(10,0));
    }

    @Test public void roundedOneHundredPercentDoesNotMeanOverBudget() {
        assertEquals(100,FinanceInsights.budgetUsagePercent(9960,10000));
        org.junit.Assert.assertFalse(FinanceInsights.isOverBudget(9960,10000));
        org.junit.Assert.assertFalse(FinanceInsights.isExactlyAtBudget(9960,10000));
        org.junit.Assert.assertTrue(FinanceInsights.hasReachedBudgetPercent(9960,10000,80));
    }

    @Test public void exactBudgetAndActualOverrunAreDifferentStates() {
        assertEquals(100,FinanceInsights.budgetUsagePercent(10000,10000));
        org.junit.Assert.assertTrue(FinanceInsights.isExactlyAtBudget(10000,10000));
        org.junit.Assert.assertFalse(FinanceInsights.isOverBudget(10000,10000));
        org.junit.Assert.assertTrue(FinanceInsights.isOverBudget(10001,10000));
        assertEquals(150,FinanceInsights.budgetUsagePercent(15000,10000));
    }

    @Test public void cycleForecastIncludesManuallyEnteredFutureTransactions() {
        assertEquals(133000,FinanceInsights.projectedBalanceFromCycle(
                100000,50000,20000,10000,5000,1000,3000));
    }

    @Test public void periodBreakdownReconcilesRecordedAndForecastIncomeExactly() {
        FinanceInsights.PeriodBreakdown breakdown=
                FinanceInsights.periodBreakdown(440000,0,1383700);
        assertEquals(440000,breakdown.recordedThroughToday);
        assertEquals(0,breakdown.enteredForFutureDates);
        assertEquals(1383700,breakdown.unpostedRecurring);
        assertEquals(1823700,breakdown.total);
    }

    @Test public void periodBreakdownSeparatesFutureEnteredTransactionsFromRecurringForecast() {
        FinanceInsights.PeriodBreakdown breakdown=
                FinanceInsights.periodBreakdown(100000,25000,70000);
        assertEquals(100000,breakdown.recordedThroughToday);
        assertEquals(25000,breakdown.enteredForFutureDates);
        assertEquals(70000,breakdown.unpostedRecurring);
        assertEquals(195000,breakdown.total);
    }

    @Test public void combinedIncomeAndExpenseBreakdownsReconcileTheirComponents() {
        FinanceInsights.PeriodBreakdown income=
                FinanceInsights.periodBreakdown(440000,0,1383700);
        FinanceInsights.PeriodBreakdown expense=
                FinanceInsights.periodBreakdown(120000,30000,50000);
        FinanceInsights.PeriodBreakdown combined=
                FinanceInsights.combinePeriodBreakdowns(income,expense);
        assertEquals(560000,combined.recordedThroughToday);
        assertEquals(30000,combined.enteredForFutureDates);
        assertEquals(1433700,combined.unpostedRecurring);
        assertEquals(2023700,combined.total);
    }
}
