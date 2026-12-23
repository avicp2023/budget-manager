package com.avicp2023.budgetmanager;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Strict, reusable parsing for amounts stored as integer agorot. */
public final class MoneyParser {
    private MoneyParser() { }

    /** Returns null for invalid input; an empty field is treated as zero. */
    public static Long parseCents(String value) {
        if(value==null)return null;
        try {
            String normalized=value.replace("₪","").replace(",","").replace(" ","").trim();
            if(normalized.isEmpty())return 0L;
            BigDecimal amount=new BigDecimal(normalized).setScale(2,RoundingMode.HALF_UP);
            return amount.movePointRight(2).longValueExact();
        } catch(Exception invalid) {
            return null;
        }
    }
}
