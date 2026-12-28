package com.avicp2023.budgetmanager;

import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class CsvSafetyTest {
    @Test public void neutralizesFormulaPrefixes() {
        assertEquals("\"'=SUM(A1:A2)\"",CsvSafety.escape("=SUM(A1:A2)"));
        assertEquals("\"'+cmd\"",CsvSafety.escape("+cmd"));
        assertEquals("\"'-1+2\"",CsvSafety.escape("-1+2"));
        assertEquals("\"'@SUM(A1)\"",CsvSafety.escape("@SUM(A1)"));
        assertEquals("\"'\\t=1+1\"",CsvSafety.escape("\t=1+1"));
    }

    @Test public void quotesAndEscapesFields() {
        assertEquals("\"דוח, \"\"שנתי\"\"\"",CsvSafety.escape("דוח, \"שנתי\""));
        assertEquals("\"תיאור רגיל\"",CsvSafety.escape("תיאור רגיל"));
    }

    @Test public void neutralizesFormulaAfterLeadingWhitespace() {
        assertEquals("\"'  =2+2\"",CsvSafety.escape("  =2+2"));
    }

    @Test public void neutralizesFormulaAfterUnicodeSpacesAndBom() {
        assertEquals("\"'\\u00A0=1+1\"",CsvSafety.escape("\u00A0=1+1"));
        assertEquals("\"'\\u202F=1+1\"",CsvSafety.escape("\u202F=1+1"));
        assertEquals("\"'\\uFEFF=1+1\"",CsvSafety.escape("\uFEFF=1+1"));
        assertEquals("\"'\\u200B=1+1\"",CsvSafety.escape("\u200B=1+1"));
    }

    @Test public void neutralizesControlsBeforeFormulaWithoutChangingData() {
        assertEquals("\"'\\r\\n=2+2\"",CsvSafety.escape("\r\n=2+2"));
        assertEquals("\"'\\u0000=cmd\"",CsvSafety.escape("\u0000=cmd"));
    }
}
