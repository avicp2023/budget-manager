package com.avicp2023.budgetmanager;

import java.math.BigDecimal;

/** Strictly converts JSON numeric values to SQLite integer fields without truncation. */
public final class BackupNumberParser {
    private BackupNumberParser() { }

    public static long toLongExact(Object value) {
        if(!(value instanceof Number))
            throw new IllegalArgumentException("A numeric value is required");
        try {
            String raw=value.toString();
            if(raw.length()>32)
                throw new IllegalArgumentException("The numeric value is too long");
            BigDecimal decimal=new BigDecimal(raw);
            if(decimal.precision()>19||decimal.scale() < -18||decimal.scale() > 19)
                throw new IllegalArgumentException("The numeric exponent or precision is too large");
            return decimal.longValueExact();
        } catch(Exception error) {
            throw new IllegalArgumentException("The numeric value must be a whole 64-bit integer",error);
        }
    }
}
