package com.avicp2023.budgetmanager;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class BackupNumberParserTest {
    @Test public void acceptsIntegralJsonNumbers() {
        assertEquals(12L,BackupNumberParser.toLongExact(12));
        assertEquals(12L,BackupNumberParser.toLongExact(12L));
        assertEquals(12L,BackupNumberParser.toLongExact(12.0d));
        assertEquals(Long.MAX_VALUE,BackupNumberParser.toLongExact(Long.MAX_VALUE));
    }

    @Test public void rejectsFractionalNumbersInsteadOfTruncating() {
        assertThrows(IllegalArgumentException.class,
                ()->BackupNumberParser.toLongExact(12.9d));
    }

    @Test public void acceptsSmallScientificNumbersAndRejectsHugeExponents() {
        assertEquals(1000L,BackupNumberParser.toLongExact(new java.math.BigDecimal("1e3")));
        assertThrows(IllegalArgumentException.class,
                ()->BackupNumberParser.toLongExact(new java.math.BigDecimal("1e1000000")));
    }

    @Test public void rejectsOverflowAndNonNumericValues() {
        assertThrows(IllegalArgumentException.class,()->BackupNumberParser.toLongExact("12"));
        assertThrows(IllegalArgumentException.class,
                ()->BackupNumberParser.toLongExact(new java.math.BigInteger("9223372036854775808")));
        assertThrows(IllegalArgumentException.class,()->BackupNumberParser.toLongExact(Double.NaN));
    }
}
