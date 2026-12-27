package com.avicp2023.budgetmanager;

import org.junit.Test;

import java.time.LocalDate;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class DateFormatsTest {
    @Test public void convertsTwoDigitDisplayDateToIso() {
        assertEquals("2026-12-09",DateFormats.toIso("09/12/26"));
    }
    @Test public void acceptsFourDigitDisplayDate() {
        assertEquals("2026-12-09",DateFormats.toIso("09/12/2026"));
    }
    @Test public void formatsIsoDateForDisplay() {
        assertEquals("09/12/26",DateFormats.display("2026-12-09"));
    }
    @Test public void rejectsInvalidCalendarDates() {
        assertNull(DateFormats.toIso("31/02/26"));
    }
    @Test public void normalizesDateUsedInTransactionSearch() {
        assertEquals("2026-12-09",DateFormats.toIso("09/12/26"));
        assertEquals("2026-12-09",DateFormats.toIso("9/12/26"));
        assertEquals("2026-12-09",DateFormats.toIso("09.12.26"));
    }
    @Test public void acceptsHyphenAndMixedDateSeparators() {
        assertEquals("2026-12-09",DateFormats.toIso("9-12-26"));
        assertEquals("2026-12-09",DateFormats.toIso("9.12-26"));
        assertEquals("2026-12-09",DateFormats.toIso("09-12/2026"));
    }
    @Test public void yearlessRecurringDueDateRollsForwardAtYearBoundary() {
        assertEquals("2027-01-02",DateFormats.toIsoForward("02/01",
                LocalDate.of(2026,12,27)));
        assertEquals("2027-12-28",DateFormats.toIsoForward("28/12",
                LocalDate.of(2027,1,3)));
    }

    @Test public void yearlessTransactionDateUsesNearestCalendarYear() {
        assertEquals("2027-01-02",DateFormats.toIsoNearest("02/01",LocalDate.of(2026,12,27)));
        assertEquals("2026-12-28",DateFormats.toIsoNearest("28/12",LocalDate.of(2027,1,3)));
    }

    @Test public void yearlessLeapDayFindsTheNextValidDate() {
        assertEquals("2028-02-29",DateFormats.toIsoForward("29/02",LocalDate.of(2026,12,27)));
        assertEquals("2028-02-29",DateFormats.toIsoNearest("29/02",LocalDate.of(2027,3,1)));
    }

    @Test public void explicitRecurringDueYearIsPreserved() {
        assertEquals("2026-01-02",DateFormats.toIsoForward("02/01/26",
                LocalDate.of(2026,12,27)));
    }

    @Test public void acceptsYearlessHyphenDate() {
        assertEquals("2026-12-09",DateFormats.toIso("9-12",2026));
    }
    @Test public void acceptsDateWithoutYearUsingCurrentYear() {
        assertEquals("2026-12-09",DateFormats.toIso("9/12",2026));
        assertEquals("2026-12-09",DateFormats.toIso("09.12",2026));
    }
    @Test public void acceptsDateWithoutYearUsingSystemCurrentYear() {
        String expected=java.time.LocalDate.of(java.time.LocalDate.now().getYear(),12,9).toString();
        assertEquals(expected,DateFormats.toIso("09/12"));
    }
    @Test public void rejectsInvalidDateWithoutYear() {
        assertNull(DateFormats.toIso("31/02",2026));
    }
    @Test public void normalizesIsoDateSearchWithoutChangingIt() {
        assertEquals("2026-12-09",DateFormats.toIso("2026-12-09"));
    }
}
