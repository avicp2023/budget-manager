package com.avicp2023.budgetmanager;

import java.time.LocalDate;

public final class RecurringDates {
    private RecurringDates() { }

    public static LocalDate next(LocalDate current,String frequency,LocalDate anchor) {
        if(current==null)throw new IllegalArgumentException("current date is required");
        if(anchor==null)anchor=current;
        switch(frequency==null?"MONTHLY":frequency) {
            case "DAILY": return current.plusDays(1);
            case "WEEKLY": return current.plusWeeks(1);
            case "BIMONTHLY": {
                LocalDate target=current.plusMonths(2);
                return target.withDayOfMonth(Math.min(anchor.getDayOfMonth(),target.lengthOfMonth()));
            }
            case "YEARLY": {
                LocalDate target=current.plusYears(1).withMonth(anchor.getMonthValue());
                return target.withDayOfMonth(Math.min(anchor.getDayOfMonth(),target.lengthOfMonth()));
            }
            default: {
                LocalDate target=current.plusMonths(1);
                return target.withDayOfMonth(Math.min(anchor.getDayOfMonth(),target.lengthOfMonth()));
            }
        }
    }

    public static LocalDate durationEndDate(LocalDate anchor,int months) {
        if(anchor==null)throw new IllegalArgumentException("anchor date is required");
        if(months<1||months>600)throw new IllegalArgumentException("duration must be 1..600 months");
        return anchor.plusMonths(months).minusDays(1);
    }
}
