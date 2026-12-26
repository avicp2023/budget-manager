package com.avicp2023.budgetmanager;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class MoneyParserTest {
    @Test public void rejectsDotWithoutChangingAnyStoredAmount() {
        assertNull(MoneyParser.parseCents("."));
        assertNull(MoneyParser.parseCents("-"));
        assertNull(MoneyParser.parseCents("1..2"));
    }

    @Test public void rejectsAmountsWithMoreThanTwoDecimalPlaces() {
        assertNull(MoneyParser.parseCents("1.505"));
        assertNull(MoneyParser.parseCents("1e2"));
    }

    @Test public void normalizesNonBreakingSpaceAndDirectionMarks() {
        assertEquals(Long.valueOf(125050),MoneyParser.parseCents("1,250.50\u00A0\u200F"));
    }

    @Test public void parsesNormalAndFormattedAmountsToAgorot() {
        assertEquals(Long.valueOf(125050),MoneyParser.parseCents("1,250.50"));
        assertEquals(Long.valueOf(-1),MoneyParser.parseCents("-0.01"));
        assertEquals(Long.valueOf(0),MoneyParser.parseCents(""));
        assertEquals(Long.valueOf(0),MoneyParser.parseCents("   "));
    }
}
