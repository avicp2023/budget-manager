package com.avicp2023.budgetmanager;

import java.math.BigDecimal;

/** Strict, reusable parsing for amounts stored as integer agorot. */
public final class MoneyParser {
    private MoneyParser() { }

    /** Removes invisible direction marks without losing ordinary word spacing. */
    public static String normalizeInvisibleCharacters(String value) {
        if(value==null)return "";
        return value.replace('\u00A0',' ')
                .replace('\u202F',' ')
                .replace("\u200E","").replace("\u200F","")
                .replace("\u202A","").replace("\u202B","")
                .replace("\u202C","").replace("\u202D","").replace("\u202E","")
                .replace("\u2066","").replace("\u2067","")
                .replace("\u2068","").replace("\u2069","");
    }

    /** Returns null for invalid input; an empty field is treated as zero. */
    public static Long parseCents(String value) {
        if(value==null)return null;
        try {
            String normalized=normalizeInvisibleCharacters(value)
                    .replace("₪","").replace(",","").replaceAll("[\\s]","").trim();
            if(normalized.isEmpty())return 0L;
            // Reject scientific notation and silent rounding beyond two decimal places.
            if(!normalized.matches("[+-]?[0-9]+(\\.[0-9]{1,2})?"))return null;
            return new BigDecimal(normalized).movePointRight(2).longValueExact();
        } catch(Exception invalid) {
            return null;
        }
    }
}
