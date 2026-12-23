package com.avicp2023.budgetmanager;

import java.math.BigDecimal;

/** Strictly converts JSON numeric values to SQLite integer fields without truncation. */
public final class BackupNumberParser {
    private BackupNumberParser() { }

    public static long toLongExact(Object value) {
        if(!(value instanceof Number))
            throw new IllegalArgumentException("A numeric value is required");
        try {
            return new BigDecimal(value.toString()).longValueExact();
        } catch(Exception error) {
            throw new IllegalArgumentException("The numeric value must be a whole 64-bit integer",error);
        }
    }
}
