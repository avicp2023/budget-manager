package com.avicp2023.budgetmanager;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
public class CsvSafetyTest {
    @Test public void neutralizesFormulaPrefixes() {
        assertEquals("\"'=SUM(A1:A2)\"",CsvSafety.escape("=SUM(A1:A2)"));
        assertEquals("\"'+cmd\"",CsvSafety.escape("+cmd"));
        assertEquals("\"'-1+2\"",CsvSafety.escape("-1+2"));
        assertEquals("\"'@SUM(A1)\"",CsvSafety.escape("@SUM(A1)"));
        assertEquals("\"'\t=1+1\"",CsvSafety.escape("\t=1+1"));
    }
    @Test public void quotesAndEscapesFields() {
        assertEquals("\"דוח, \"\"שנתי\"\"\"",CsvSafety.escape("דוח, \"שנתי\""));
        assertEquals("\"תיאור רגיל\"",CsvSafety.escape("תיאור רגיל"));
    }
    @Test public void neutralizesFormulaAfterLeadingWhitespace() {
        // The neutralizing apostrophe is intentionally placed before leading spaces,
        // so spreadsheet applications cannot trim the spaces and expose a formula.
        assertEquals("\"'  =2+2\"",CsvSafety.escape("  =2+2"));
    }
}
