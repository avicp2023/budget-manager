package com.avicp2023.budgetmanager;

import java.math.BigDecimal;

/** Strict, reusable parsing for amounts stored as integer agorot. */
public final class MoneyParser {
    /** Maximum supported individual transaction or budget amount: ₪100,000,000. */
    public static final long MAX_AMOUNT_CENTS=10_000_000_000L;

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

    /**
     * Accepts decimal commas (12,50) and correctly grouped thousands
     * (1,250.50 or 1.250,50). A lone comma followed by one or two digits
     * is treated as a decimal separator; three-digit groups are thousands.
     */
    private static String normalizeSeparators(String value) {
        boolean comma=value.indexOf(',')>=0;
        boolean dot=value.indexOf('.')>=0;
        if(comma&&dot) {
            if(value.lastIndexOf('.')>value.lastIndexOf(',')) {
                if(!value.matches("[+-]?[0-9]{1,3}(,[0-9]{3})+(\\.[0-9]{1,2})?"))return null;
                return value.replace(",","");
            }
            if(!value.matches("[+-]?[0-9]{1,3}(\\.[0-9]{3})+,[0-9]{1,2}"))return null;
            return value.replace(".","").replace(',', '.');
        }
        if(comma) {
            if(value.matches("[+-]?[0-9]{1,3}(,[0-9]{3})+"))return value.replace(",","");
            if(value.matches("[+-]?[0-9]+,[0-9]{1,2}"))return value.replace(',', '.');
            return null;
        }
        return value;
    }

    /** Returns null for invalid input; an empty field is treated as zero. */
    public static Long parseCents(String value) {
        if(value==null)return null;
        try {
            String normalized=normalizeInvisibleCharacters(value)
                    .replace("₪","").replaceAll("[\\s]","").trim();
            if(normalized.isEmpty())return 0L;
            normalized=normalizeSeparators(normalized);
            if(normalized==null)return null;
            // Reject scientific notation and silent rounding beyond two decimal places.
            if(!normalized.matches("[+-]?[0-9]+(\\.[0-9]{1,2})?"))return null;
            long cents=new BigDecimal(normalized).movePointRight(2).longValueExact();
            if(cents>MAX_AMOUNT_CENTS||cents< -MAX_AMOUNT_CENTS)return null;
            return cents;
        } catch(Exception invalid) {
            return null;
        }
    }
}
