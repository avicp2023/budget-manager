package com.avicp2023.budgetmanager;

import org.junit.Test;
import java.time.LocalDate;
import static org.junit.Assert.assertEquals;

public class RecurringDatesTest {
    @Test public void monthlyEndOfMonthReturnsToOriginalDayWhenAvailable() {
        LocalDate anchor=LocalDate.of(2027,1,31);
        LocalDate february=RecurringDates.next(anchor,"MONTHLY",anchor);
        assertEquals(LocalDate.of(2027,2,28),february);
        LocalDate march=RecurringDates.next(february,"MONTHLY",anchor);
        assertEquals(LocalDate.of(2027,3,31),march);
        assertEquals(LocalDate.of(2027,4,30),RecurringDates.next(march,"MONTHLY",anchor));
    }
    @Test public void bimonthlyEndOfMonthKeepsTheOriginalAnchor() {
        LocalDate anchor=LocalDate.of(2027,12,31);
        LocalDate february=RecurringDates.next(anchor,"BIMONTHLY",anchor);
        assertEquals(LocalDate.of(2028,2,29),february);
        LocalDate april=RecurringDates.next(february,"BIMONTHLY",anchor);
        assertEquals(LocalDate.of(2028,4,30),april);
        assertEquals(LocalDate.of(2028,6,30),RecurringDates.next(april,"BIMONTHLY",anchor));
    }
    @Test public void yearlyLeapDayReturnsToLeapDayAfterNonLeapYear() {
        LocalDate anchor=LocalDate.of(2024,2,29);
        LocalDate nonLeap=RecurringDates.next(anchor,"YEARLY",anchor);
        assertEquals(LocalDate.of(2025,2,28),nonLeap);
        LocalDate following=RecurringDates.next(nonLeap,"YEARLY",anchor);
        assertEquals(LocalDate.of(2026,2,28),following);
        LocalDate nextNonLeap=RecurringDates.next(following,"YEARLY",anchor);
        assertEquals(LocalDate.of(2027,2,28),nextNonLeap);
        assertEquals(LocalDate.of(2028,2,29),RecurringDates.next(nextNonLeap,"YEARLY",anchor));
    }
    @Test public void durationDoesNotIncludeTheNextAnniversaryCharge() {
        assertEquals(LocalDate.of(2027,3,9),RecurringDates.durationEndDate(LocalDate.of(2027,1,10),2));
        assertEquals(LocalDate.of(2027,2,27),RecurringDates.durationEndDate(LocalDate.of(2027,1,31),1));
    }

    @Test public void monthlyScheduleDoesNotJumpToOldAnchorNineDaysLater() {
        LocalDate oldAnchor=LocalDate.of(2027,1,2);
        LocalDate shiftedDue=LocalDate.of(2026,12,24);
        LocalDate next=RecurringDates.next(shiftedDue,"MONTHLY",oldAnchor);
        assertEquals(LocalDate.of(2027,1,24),next);
        assertEquals(LocalDate.of(2027,2,24),RecurringDates.next(next,"MONTHLY",oldAnchor));
    }

    @Test public void monthlyMonthEndAnchorSurvivesLegitimateFebruaryClamping() {
        LocalDate anchor=LocalDate.of(2027,1,31);
        LocalDate february=RecurringDates.next(anchor,"MONTHLY",anchor);
        assertEquals(LocalDate.of(2027,2,28),february);
        assertEquals(LocalDate.of(2027,3,31),RecurringDates.next(february,"MONTHLY",anchor));
    }

    @Test public void yearlyScheduleReanchorsWhenStoredMonthDoesNotMatchDueDate() {
        LocalDate oldAnchor=LocalDate.of(2027,1,2);
        LocalDate shiftedDue=LocalDate.of(2026,12,24);
        assertEquals(LocalDate.of(2027,12,24),
                RecurringDates.next(shiftedDue,"YEARLY",oldAnchor));
    }
}
