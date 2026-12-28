package com.avicp2023.budgetmanager;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/** Converts the short DD/MM/YY UI format to the ISO format stored in SQLite. */
public final class DateFormats {
    private static final DateTimeFormatter DISPLAY = DateTimeFormatter.ofPattern("dd/MM/yy");

    private DateFormats() { }

    public static String toIso(String input){return toIsoNearest(input,LocalDate.now());}

    /** True when the user supplied a year explicitly (DD/MM/YY, DD/MM/YYYY or ISO). */
    public static boolean hasExplicitYear(String input) {
        if(input==null)return false;
        String value=MoneyParser.normalizeInvisibleCharacters(input).trim();
        if(value.isEmpty())return false;
        try { LocalDate.parse(value); return true; } catch(Exception ignored) { }
        String[] parts=value.split("[/.-]",-1);
        return parts.length==3;
    }
    public static String toIsoNearest(String input,LocalDate referenceDate){
        if(input==null)return null;String value=MoneyParser.normalizeInvisibleCharacters(input).trim();if(value.isEmpty())return null;try{return LocalDate.parse(value).toString();}catch(Exception ignored){}
        String[] parts=value.split("[/.-]",-1);LocalDate reference=referenceDate==null?LocalDate.now():referenceDate;if(parts.length==3)return toIso(value,reference.getYear());if(parts.length!=2)return null;
        try{int day=Integer.parseInt(parts[0]),month=Integer.parseInt(parts[1]);LocalDate best=null;long bestDistance=Long.MAX_VALUE;for(int year=reference.getYear()-8;year<=reference.getYear()+8;year++){try{LocalDate candidate=LocalDate.of(year,month,day);long distance=Math.abs(java.time.temporal.ChronoUnit.DAYS.between(reference,candidate));if(distance<bestDistance||(distance==bestDistance&&best!=null&&candidate.isAfter(best))){best=candidate;bestDistance=distance;}}catch(Exception ignored){}}return best==null?null:best.toString();}catch(Exception ignored){return null;}
    }

    /**
     * Parses a date used as an upcoming recurring due date. Explicit years are
     * respected; a yearless date is assigned to the current year unless that
     * calendar date has already passed, in which case the next year is used.
     */
    public static String toIsoForward(String input,LocalDate referenceDate) {
        if(input==null)return null;
        String value=MoneyParser.normalizeInvisibleCharacters(input).trim();
        if(value.isEmpty())return null;
        try{return LocalDate.parse(value).toString();}catch(Exception ignored){}
        String[] parts=value.split("[/.-]",-1);
        LocalDate reference=referenceDate==null?LocalDate.now():referenceDate;
        if(parts.length!=2)return toIso(value,reference.getYear());
        try {
            int day=Integer.parseInt(parts[0]),month=Integer.parseInt(parts[1]);
            for(int year=reference.getYear();year<=reference.getYear()+8;year++) {
                try {
                    LocalDate candidate=LocalDate.of(year,month,day);
                    if(!candidate.isBefore(reference))return candidate.toString();
                } catch(Exception invalidYear) { }
            }
            return null;
        } catch(Exception invalid) { return null; }
    }

    /** Parses DD/MM, DD/MM/YY, DD/MM/YYYY and ISO dates. */
    public static String toIso(String input,int defaultYear) {
        if(input==null) return null;
        String value=MoneyParser.normalizeInvisibleCharacters(input).trim();
        if(value.isEmpty()) return null;
        try {
            return LocalDate.parse(value).toString();
        } catch(Exception ignored) { }
        String[] parts=value.split("[/.-]",-1);
        if(parts.length!=2&&parts.length!=3) return null;
        try {
            int day=Integer.parseInt(parts[0]);
            int month=Integer.parseInt(parts[1]);
            int year=defaultYear;
            if(parts.length==3){
                if(parts[2].length()!=2&&parts[2].length()!=4)return null;
                year=Integer.parseInt(parts[2]);
                if(parts[2].length()==2)year+=2000;
            }
            return LocalDate.of(year,month,day).toString();
        } catch(Exception ignored) {
            return null;
        }
    }

    public static String display(String isoOrDisplay) {
        String iso=toIso(isoOrDisplay);
        if(iso==null) return isoOrDisplay==null?"":isoOrDisplay;
        return LocalDate.parse(iso).format(DISPLAY);
    }
}
