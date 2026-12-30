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
}    @Test public void bimonthlyEndOfMonthKeepsTheOriginalAnchor() {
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

    @Test public void monthlyEditSkipsMonthThatAlreadyHasRecordedCharge() {
        LocalDate editedDue=LocalDate.of(2026,11,28);
        LocalDate anchor=editedDue;
        LocalDate candidate=RecurringDates.next(editedDue,"MONTHLY",anchor);
        LocalDate latestRecorded=LocalDate.of(2026,12,22);
        assertEquals(LocalDate.of(2027,1,28),
                RecurringDates.nextAfterLatestRecorded(candidate,"MONTHLY",anchor,latestRecorded));
    }

    @Test public void monthlyEditDoesNotSkipFollowingMonthWithoutExistingCharge() {
        LocalDate editedDue=LocalDate.of(2026,11,28);
        LocalDate anchor=editedDue;
        LocalDate candidate=RecurringDates.next(editedDue,"MONTHLY",anchor);
        assertEquals(LocalDate.of(2026,12,28),
                RecurringDates.nextAfterLatestRecorded(candidate,"MONTHLY",anchor,
                        LocalDate.of(2026,11,22)));
    }

    @Test public void bimonthlyEditSkipsAlreadyChargedMonth() {
        LocalDate editedDue=LocalDate.of(2026,10,28);
        LocalDate anchor=editedDue;
        LocalDate candidate=RecurringDates.next(editedDue,"BIMONTHLY",anchor);
        assertEquals(LocalDate.of(2027,2,28),
                RecurringDates.nextAfterLatestRecorded(candidate,"BIMONTHLY",anchor,
                        LocalDate.of(2026,12,22)));
    }

    @Test public void weeklyEditAdvancesUntilAfterLatestRecordedDate() {
        LocalDate editedDue=LocalDate.of(2026,12,1);
        LocalDate candidate=RecurringDates.next(editedDue,"WEEKLY",editedDue);
        assertEquals(LocalDate.of(2026,12,29),
                RecurringDates.nextAfterLatestRecorded(candidate,"WEEKLY",editedDue,
                        LocalDate.of(2026,12,22)));
    }

    @Test public void futureFirstTransactionIsClampedToToday() {
        LocalDate today=LocalDate.of(2026,12,22);
        assertEquals(today,RecurringDates.notAfterToday(LocalDate.of(2027,1,2),today));
        assertEquals(LocalDate.of(2026,12,10),
                RecurringDates.notAfterToday(LocalDate.of(2026,12,10),today));
    }

    @Test public void durationEndRemainsTheDayBeforeAnniversary() {
        assertEquals(LocalDate.of(2027,3,9),
                RecurringDates.durationEndDate(LocalDate.of(2027,1,10),2));
        assertEquals(LocalDate.of(2027,2,27),
                RecurringDates.durationEndDate(LocalDate.of(2027,1,31),1));
    }

    @Test public void movingScheduleKeepsTheSixRemainingMonthlyCharges() {
        LocalDate oldAnchor=LocalDate.of(2026,1,10);
        LocalDate oldEnd=RecurringDates.durationEndDate(oldAnchor,12);
        int remaining=RecurringDates.countOccurrencesThrough(
                LocalDate.of(2026,7,10),oldEnd,"MONTHLY",oldAnchor);
        assertEquals(6,remaining);
        assertEquals(LocalDate.of(2026,12,15),
                RecurringDates.endDateAfterOccurrences(LocalDate.of(2026,7,15),
                        "MONTHLY",LocalDate.of(2026,7,15),remaining));
    }

    @Test public void durationRemainingCountKeepsMonthEndAnchor() {
        LocalDate oldAnchor=LocalDate.of(2027,1,31);
        LocalDate oldEnd=RecurringDates.durationEndDate(oldAnchor,6);
        int remaining=RecurringDates.countOccurrencesThrough(
                LocalDate.of(2027,4,30),oldEnd,"MONTHLY",oldAnchor);
        assertEquals(3,remaining);
        assertEquals(LocalDate.of(2027,8,30),
                RecurringDates.endDateAfterOccurrences(LocalDate.of(2027,6,30),
                        "MONTHLY",LocalDate.of(2027,6,30),remaining));
    }

    @Test public void durationWithNoRemainingChargesDoesNotCreateAnotherDueDate() {
        LocalDate next=LocalDate.of(2027,4,10);
        assertEquals(LocalDate.of(2027,4,9),
                RecurringDates.endDateAfterOccurrences(next,"MONTHLY",next,0));
    }

    @Test public void movingFirstChargeFarAheadKeepsAllElevenRemainingCharges() {
        LocalDate originalAnchor=LocalDate.of(2026,1,10);
        LocalDate originalEnd=RecurringDates.durationEndDate(originalAnchor,12);
        int remaining=RecurringDates.countOccurrencesThrough(
                LocalDate.of(2026,2,10),originalEnd,"MONTHLY",originalAnchor);
        assertEquals(11,remaining);
        assertEquals(LocalDate.of(2027,11,10),
                RecurringDates.endDateAfterOccurrences(LocalDate.of(2027,1,10),
                        "MONTHLY",LocalDate.of(2027,1,10),remaining));
    }

    @Test public void changingFrequencyKeepsTheOriginalCalendarEndDate() {
        LocalDate originalAnchor=LocalDate.of(2026,1,10);
        LocalDate originalEnd=RecurringDates.durationEndDate(originalAnchor,6);
        assertEquals(LocalDate.of(2026,7,9),originalEnd);
        assertEquals(originalEnd,RecurringDates.preservedDurationEndDate(
                originalEnd,originalAnchor,6));
    }

    @Test public void frequencyChangeCanReconstructEndDateForOlderRuleWithoutStoredBoundary() {
        LocalDate originalAnchor=LocalDate.of(2026,1,31);
        assertEquals(LocalDate.of(2026,7,30),
                RecurringDates.preservedDurationEndDate(null,originalAnchor,6));
    }

    @Test public void editingHistoricalChargeWithoutMovingItsDatePreservesCurrentAnchor() {
        LocalDate historicalCharge=LocalDate.of(2026,12,10);
        LocalDate currentAnchor=LocalDate.of(2026,12,20);
        assertEquals(currentAnchor,RecurringDates.anchorAfterTransactionEdit(
                historicalCharge,currentAnchor,false));
    }

    @Test public void movingHistoricalChargeIntentionallyCreatesANewAnchor() {
        LocalDate movedCharge=LocalDate.of(2026,12,20);
        LocalDate oldAnchor=LocalDate.of(2026,12,10);
        assertEquals(movedCharge,RecurringDates.anchorAfterTransactionEdit(
                movedCharge,oldAnchor,true));
    }

    @Test public void automaticallyEndedRuleReactivatesOnlyWhenExtensionIncludesNextDue() {
        LocalDate nextDue=LocalDate.of(2026,7,10);
        LocalDate oldEnd=LocalDate.of(2026,7,9);
        assertEquals(true,RecurringDates.shouldReactivateAfterEndExtension(false,
                nextDue,oldEnd,LocalDate.of(2026,8,9),nextDue));
        assertEquals(false,RecurringDates.shouldReactivateAfterEndExtension(false,
                nextDue,oldEnd,LocalDate.of(2026,7,9),nextDue));
    }

    @Test public void manuallyPausedRuleIsNotAutomaticallyReactivated() {
        LocalDate nextDue=LocalDate.of(2026,6,10);
        LocalDate oldEnd=LocalDate.of(2026,7,9);
        assertEquals(false,RecurringDates.shouldReactivateAfterEndExtension(false,
                nextDue,oldEnd,LocalDate.of(2026,8,9),nextDue));
        assertEquals(false,RecurringDates.shouldReactivateAfterEndExtension(true,
                nextDue,oldEnd,LocalDate.of(2026,8,9),nextDue));
    }

    @Test public void editingDetailsAfterOneOffDateShiftPreservesOriginalRecurringSlot() {
        assertEquals("2026-11-30",RecurringDates.recurringDueAfterEdit(
                "2026-11-30","2026-12-01",false));
    }

    @Test public void movingTransactionDateDoesNotMoveItsRecurringSlot() {
        assertEquals("2026-11-30",RecurringDates.recurringDueAfterEdit(
                "2026-11-30","2026-12-01",true));
    }

    @Test public void changingDurationMonthsChangesTotalFromOriginalStartDate() {
        LocalDate originalStart=LocalDate.of(2026,1,10);
        assertEquals(LocalDate.of(2026,3,9),
                RecurringDates.endDateForTotalDuration(originalStart,2));
        assertEquals(LocalDate.of(2026,7,9),
                RecurringDates.endDateForTotalDuration(originalStart,6));
    }

    @Test public void monthlyOccupiedRangeIncludesDueMonth() {
        LocalDate due=LocalDate.of(2026,5,15);
        assertEquals(LocalDate.of(2026,5,1),RecurringDates.recurringPeriodStart(due,"MONTHLY"));
        assertEquals(LocalDate.of(2026,6,1),RecurringDates.recurringPeriodEnd(due,"MONTHLY"));
    }
    @Test public void monthlyOccupiedRangesFollowConfiguredBudgetCycle() {
        LocalDate decemberSecond=LocalDate.of(2026,12,2);
        LocalDate decemberTwentyFourth=LocalDate.of(2026,12,24);

        LocalDate firstCycleStart=RecurringDates.recurringPeriodStart(
                decemberSecond,"MONTHLY",15);
        LocalDate firstCycleEnd=RecurringDates.recurringPeriodEnd(
                decemberSecond,"MONTHLY",15);
        LocalDate secondCycleStart=RecurringDates.recurringPeriodStart(
                decemberTwentyFourth,"MONTHLY",15);
        LocalDate secondCycleEnd=RecurringDates.recurringPeriodEnd(
                decemberTwentyFourth,"MONTHLY",15);

        assertEquals(LocalDate.of(2026,11,15),firstCycleStart);
        assertEquals(LocalDate.of(2026,12,15),firstCycleEnd);
        assertEquals(LocalDate.of(2026,12,15),secondCycleStart);
        assertEquals(LocalDate.of(2027,1,15),secondCycleEnd);
        assertEquals(firstCycleEnd,secondCycleStart);
    }

    @Test public void monthlyOccupancyWithFirstDayStillMatchesCalendarMonth() {
        LocalDate due=LocalDate.of(2026,12,24);
        assertEquals(LocalDate.of(2026,12,1),
                RecurringDates.recurringPeriodStart(due,"MONTHLY",1));
        assertEquals(LocalDate.of(2027,1,1),
                RecurringDates.recurringPeriodEnd(due,"MONTHLY",1));
    }

    @Test public void nonMonthlyOccupancyKeepsItsPreviousIntervals() {
        LocalDate due=LocalDate.of(2026,12,24);
        assertEquals(RecurringDates.recurringPeriodStart(due,"BIMONTHLY"),
                RecurringDates.recurringPeriodStart(due,"BIMONTHLY",15));
        assertEquals(RecurringDates.recurringPeriodEnd(due,"WEEKLY"),
                RecurringDates.recurringPeriodEnd(due,"WEEKLY",15));
    }

    @Test public void bimonthlyOccupiedRangeIncludesMovedPreviousMonth() {
        LocalDate due=LocalDate.of(2026,3,15);
        assertEquals(LocalDate.of(2026,2,1),RecurringDates.recurringPeriodStart(due,"BIMONTHLY"));
        assertEquals(LocalDate.of(2026,4,1),RecurringDates.recurringPeriodEnd(due,"BIMONTHLY"));
    }
    @Test public void yearlyOccupiedRangeCoversElevenPreviousMonths() {
        LocalDate due=LocalDate.of(2027,1,10);
        assertEquals(LocalDate.of(2026,2,1),RecurringDates.recurringPeriodStart(due,"YEARLY"));
        assertEquals(LocalDate.of(2027,2,1),RecurringDates.recurringPeriodEnd(due,"YEARLY"));
    }
    @Test public void movingAHistoricalOccurrenceKeepsTheFirstMissedDueForBackfill() {
        LocalDate edited=LocalDate.of(2026,10,12);
        LocalDate today=LocalDate.of(2026,12,23);
        LocalDate firstDue=RecurringDates.firstDueAfterEditedOccurrence(edited,"MONTHLY",edited);
        assertEquals(LocalDate.of(2026,11,12),firstDue);
        org.junit.Assert.assertTrue(firstDue.isBefore(today));
    }

    @Test public void shortMonthsDoNotPlaceTwoMonthlyChargesInTheSameDay29Cycle() {
        LocalDate anchor=LocalDate.of(2026,1,28);
        LocalDate february=RecurringDates.nextInBudgetCycle(
                anchor,"MONTHLY",anchor,29);
        assertEquals(LocalDate.of(2026,2,28),february);
        assertEquals(LocalDate.of(2026,3,29),
                RecurringDates.nextInBudgetCycle(february,"MONTHLY",anchor,29));
    }

    @Test public void shortMonthsDoNotPlaceTwoMonthlyChargesInTheSameDay30Cycle() {
        LocalDate anchor=LocalDate.of(2026,1,29);
        LocalDate february=RecurringDates.nextInBudgetCycle(
                anchor,"MONTHLY",anchor,30);
        assertEquals(LocalDate.of(2026,2,28),february);
        assertEquals(LocalDate.of(2026,3,30),
                RecurringDates.nextInBudgetCycle(february,"MONTHLY",anchor,30));
    }

    @Test public void shortMonthsDoNotPlaceTwoMonthlyChargesInTheSameDay31Cycle() {
        LocalDate anchor=LocalDate.of(2026,1,30);
        LocalDate february=RecurringDates.nextInBudgetCycle(
                anchor,"MONTHLY",anchor,31);
        assertEquals(LocalDate.of(2026,2,28),february);
        assertEquals(LocalDate.of(2026,3,31),
                RecurringDates.nextInBudgetCycle(february,"MONTHLY",anchor,31));
    }

    @Test public void day31CycleKeepsOriginalAnchorAcrossRepeatedClampedMonths() {
        LocalDate anchor=LocalDate.of(2026,1,28);
        LocalDate due=LocalDate.of(2026,2,28);
        assertEquals(anchor,RecurringDates.alignAnchorToCurrentDue(due,"MONTHLY",anchor,31));
        due=RecurringDates.nextInBudgetCycle(due,"MONTHLY",anchor,31);
        assertEquals(LocalDate.of(2026,3,31),due);
        assertEquals(anchor,RecurringDates.alignAnchorToCurrentDue(due,"MONTHLY",anchor,31));
        due=RecurringDates.nextInBudgetCycle(due,"MONTHLY",anchor,31);
        assertEquals(LocalDate.of(2026,4,30),due);
        assertEquals(anchor,RecurringDates.alignAnchorToCurrentDue(due,"MONTHLY",anchor,31));
        due=RecurringDates.nextInBudgetCycle(due,"MONTHLY",anchor,31);
        assertEquals(LocalDate.of(2026,5,31),due);
        assertEquals(anchor,RecurringDates.alignAnchorToCurrentDue(due,"MONTHLY",anchor,31));
    }

    @Test public void fifteenthDayCycleKeepsTheSelectedDueDay() {
        LocalDate second=LocalDate.of(2026,1,2);
        LocalDate twentyFourth=LocalDate.of(2026,1,24);
        assertEquals(LocalDate.of(2026,2,2),
                RecurringDates.nextInBudgetCycle(second,"MONTHLY",second,15));
        assertEquals(LocalDate.of(2026,2,24),
                RecurringDates.nextInBudgetCycle(twentyFourth,"MONTHLY",twentyFourth,15));
    }

    @Test public void dailyNextDueAdvancesByOneDay() {
        LocalDate edited=LocalDate.of(2026,12,20);
        assertEquals(LocalDate.of(2026,12,21),
                RecurringDates.firstDueAfterEditedOccurrence(edited,"DAILY",edited));
    }

    @Test public void activationAdvancesOnlyToTheFirstDueDateOnOrAfterToday() {
        assertEquals(LocalDate.of(2026,12,4),
                RecurringDates.advanceToOnOrAfter(LocalDate.of(2026,12,1),
                        LocalDate.of(2026,12,4),"DAILY",LocalDate.of(2026,12,1),3));
    }

    @Test public void activationStopsWhenTheConfiguredAdvanceLimitIsExceeded() {
        org.junit.Assert.assertThrows(IllegalStateException.class,
                ()->RecurringDates.advanceToOnOrAfter(LocalDate.of(2026,12,1),
                        LocalDate.of(2026,12,4),"DAILY",LocalDate.of(2026,12,1),2));
    }

    @Test public void activationRejectsNegativeAdvanceLimit() {
        org.junit.Assert.assertThrows(IllegalArgumentException.class,
                ()->RecurringDates.advanceToOnOrAfter(LocalDate.of(2026,12,1),
                        LocalDate.of(2026,12,4),"DAILY",LocalDate.of(2026,12,1),-1));
    }
    @Test public void monthlyAnchorRestoresDaysTwentyNineThirtyAndThirtyOneAfterFebruary() {
        for(int day=29;day<=31;day++) {
            LocalDate anchor=LocalDate.of(2027,1,day);
            LocalDate february=RecurringDates.next(anchor,"MONTHLY",anchor);
            assertEquals(LocalDate.of(2027,2,28),february);
            LocalDate march=RecurringDates.next(february,"MONTHLY",anchor);
            assertEquals(LocalDate.of(2027,3,day),march);
        }
    }


    @Test public void monthlyAnchorOnDecember30SurvivesYearBoundaryAndFebruaryClamping() {
        LocalDate anchor=LocalDate.of(2026,12,30);
        LocalDate january=RecurringDates.next(anchor,"MONTHLY",anchor);
        assertEquals(LocalDate.of(2027,1,30),january);
        LocalDate february=RecurringDates.next(january,"MONTHLY",anchor);
        assertEquals(LocalDate.of(2027,2,28),february);
        assertEquals(LocalDate.of(2027,3,30),RecurringDates.next(february,"MONTHLY",anchor));
    }

    @Test public void monthlyAnchorOnDecember31SurvivesYearBoundaryAndFebruaryClamping() {
        LocalDate anchor=LocalDate.of(2026,12,31);
        LocalDate january=RecurringDates.next(anchor,"MONTHLY",anchor);
        assertEquals(LocalDate.of(2027,1,31),january);
        LocalDate february=RecurringDates.next(january,"MONTHLY",anchor);
        assertEquals(LocalDate.of(2027,2,28),february);
        assertEquals(LocalDate.of(2027,3,31),RecurringDates.next(february,"MONTHLY",anchor));
    }

}
