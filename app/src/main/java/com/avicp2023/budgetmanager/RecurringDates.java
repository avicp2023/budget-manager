package com.avicp2023.budgetmanager;

import java.time.LocalDate;

public final class RecurringDates {
    private RecurringDates() { }

    /**
     * Reconciles a stored anchor with the next due date before calculating another
     * occurrence. If the current due date no longer belongs to the anchored schedule,
     * it becomes the new anchor. Legitimate month-end and leap-day clamping is retained.
     */
    public static LocalDate alignAnchorToCurrentDue(LocalDate current,String frequency,
                                                     LocalDate anchor) {
        if(current==null)throw new IllegalArgumentException("current date is required");
        if(anchor==null)return current;
        String interval=frequency==null?"MONTHLY":frequency;
        switch(interval) {
            case "MONTHLY":
            case "BIMONTHLY": {
                int expectedDay=Math.min(anchor.getDayOfMonth(),current.lengthOfMonth());
                return current.getDayOfMonth()==expectedDay?anchor:current;
            }
            case "YEARLY": {
                int expectedDay=Math.min(anchor.getDayOfMonth(),current.lengthOfMonth());
                return current.getMonthValue()==anchor.getMonthValue()&&
                        current.getDayOfMonth()==expectedDay?anchor:current;
            }
            default:
                return anchor;
        }
    }

    public static LocalDate next(LocalDate current,String frequency,LocalDate anchor) {
        if(current==null)throw new IllegalArgumentException("current date is required");
        anchor=alignAnchorToCurrentDue(current,frequency,anchor);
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
