package com.avicp2023.budgetmanager;

import org.junit.Test;
import java.time.LocalDate;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class TransactionSearchQueryTest {
    @Test public void ambiguousValueSearchesDateAndAmount() {
        TransactionSearchQuery q=TransactionSearchQuery.parse("10.05");
        assertEquals(TransactionSearchQuery.Mode.DATE_OR_AMOUNT,q.mode);
        assertEquals(LocalDate.of(LocalDate.now().getYear(),5,10).toString(),q.exactDate);
        assertEquals(Long.valueOf(1005L),q.amountCents);
    }
    @Test public void currencyPrefixForcesAmountOnly() {
        TransactionSearchQuery q=TransactionSearchQuery.parse("₪10.05");
        assertEquals(TransactionSearchQuery.Mode.AMOUNT,q.mode);
        assertNull(q.exactDate);
        assertEquals(Long.valueOf(1005L),q.amountCents);
    }
    @Test public void amountPrefixForcesAmountOnly() {
        assertEquals(TransactionSearchQuery.Mode.AMOUNT,TransactionSearchQuery.parse("סכום:10.05").mode);
    }
    @Test public void datePrefixForcesDateOnly() {
        TransactionSearchQuery q=TransactionSearchQuery.parse("תאריך:10.05");
        assertEquals(TransactionSearchQuery.Mode.DATE,q.mode);
        assertNull(q.amountCents);
    }
    @Test public void fullYearDateIsOnlyADate() {
        TransactionSearchQuery q=TransactionSearchQuery.parse("10.05.2026");
        assertEquals(TransactionSearchQuery.Mode.DATE,q.mode);
        assertNull(q.amountCents);
    }
    @Test public void searchDoesNotRoundInvalidThreeDecimalAmounts() {
        TransactionSearchQuery q=TransactionSearchQuery.parse("1.505");
        assertEquals(TransactionSearchQuery.Mode.TEXT,q.mode);
        assertNull(q.amountCents);
    }

    @Test public void pastedDirectionMarksDoNotBreakSearchParsing() {
        TransactionSearchQuery q=TransactionSearchQuery.parse("\u200F10.05\u00A0");
        assertEquals(TransactionSearchQuery.Mode.DATE_OR_AMOUNT,q.mode);
        assertEquals(Long.valueOf(1005L),q.amountCents);
    }
    @Test public void plainIntegerSearchesAsAmount() {
        TransactionSearchQuery q=TransactionSearchQuery.parse("10");
        assertEquals(TransactionSearchQuery.Mode.AMOUNT,q.mode);
        assertEquals(Long.valueOf(1000L),q.amountCents);
    }
}
