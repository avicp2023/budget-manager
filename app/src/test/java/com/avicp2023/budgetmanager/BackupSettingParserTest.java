package com.avicp2023.budgetmanager;

import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class BackupSettingParserTest {
    @Test public void normalizesWholeDecimalAndScientificNotation() {
        assertEquals("100",BackupSettingParser.normalize("opening_balance","100.00"));
        assertEquals("1000",BackupSettingParser.normalize("monthly_budget","1e3"));
        assertEquals("-250",BackupSettingParser.normalize("opening_balance","-250.00"));
    }

    @Test public void normalizesBudgetCycleDayAndRetainsEmptyValues() {
        assertEquals("15",BackupSettingParser.normalize("budget_cycle_start_day","015.0"));
        assertEquals("",BackupSettingParser.normalize("yearly_budget",""));
    }

    @Test public void rejectsFractionsOverflowAndInvalidRanges() {
        assertThrows(IllegalArgumentException.class,
                ()->BackupSettingParser.normalize("opening_balance","10.5"));
        assertThrows(IllegalArgumentException.class,
                ()->BackupSettingParser.normalize("opening_balance","9223372036854775808"));
        assertThrows(IllegalArgumentException.class,
                ()->BackupSettingParser.normalize("monthly_budget","-1"));
        assertThrows(IllegalArgumentException.class,
                ()->BackupSettingParser.normalize("budget_cycle_start_day","32"));
    }

    @Test public void leavesTextSettingsUntouched() {
        assertEquals("יעד חיסכון",BackupSettingParser.normalize("savings_goal_name","יעד חיסכון"));
    }
}
