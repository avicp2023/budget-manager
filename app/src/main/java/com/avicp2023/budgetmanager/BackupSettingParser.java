package com.avicp2023.budgetmanager;

import java.math.BigDecimal;

/** Canonicalizes validated numeric backup settings to the integer format read by the app. */
public final class BackupSettingParser {
    private BackupSettingParser() { }

    public static String normalize(String key,String value) {
        if(value==null)throw new IllegalArgumentException("A setting value is required");
        if(!isNumericSetting(key)||value.trim().isEmpty())return value;
        final long parsed;
        try {
            parsed=new BigDecimal(value.trim()).longValueExact();
        } catch(Exception error) {
            throw new IllegalArgumentException("The setting must be a whole 64-bit integer: "+key,error);
        }
        if("budget_cycle_start_day".equals(key)) {
            if(parsed<1||parsed>31)
                throw new IllegalArgumentException("Budget cycle start day must be between 1 and 31");
        } else {
            if(!"opening_balance".equals(key)&&parsed<0)
                throw new IllegalArgumentException("This setting cannot be negative: "+key);
            if(parsed>MoneyParser.MAX_AMOUNT_CENTS||parsed< -MoneyParser.MAX_AMOUNT_CENTS)
                throw new IllegalArgumentException("The setting exceeds the supported amount limit: "+key);
        }
        return Long.toString(parsed);
    }

    private static boolean isNumericSetting(String key) {
        return "opening_balance".equals(key)||"budget_cycle_start_day".equals(key)||
                "monthly_budget".equals(key)||"yearly_budget".equals(key)||
                "savings_goal_amount".equals(key)||"savings_goal_saved".equals(key);
    }
}
