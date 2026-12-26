package com.avicp2023.budgetmanager;

import java.time.LocalDate;
import java.time.YearMonth;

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

    /**
     * Budget-cycle clamping can deliberately move a monthly occurrence to the
     * first day of the next cycle. That shifted date is not a user-edited anchor.
     */
    public static LocalDate alignAnchorToCurrentDue(LocalDate current,String frequency,
                                                     LocalDate anchor,int budgetCycleStartDay) {
        if(current==null)throw new IllegalArgumentException("current date is required");
        if(anchor==null)return current;
        if(isMonthly(frequency)) {
            int startDay=validBudgetCycleStartDay(budgetCycleStartDay);
            if(current.equals(BudgetCycle.startFor(current,startDay)) &&
                    anchor.getDayOfMonth()<startDay)
                return anchor;
        }
        return alignAnchorToCurrentDue(current,frequency,anchor);
    }

    /** Calendar range occupied by a recurring charge slot, including its prior interval. */
    public static LocalDate recurringPeriodStart(LocalDate due,String frequency) {
        if(due==null)throw new IllegalArgumentException("due date is required");
        String f=frequency==null?"MONTHLY":frequency;
        int months="YEARLY".equals(f)?12:"BIMONTHLY".equals(f)?2:"MONTHLY".equals(f)?1:0;
        return months>0?due.withDayOfMonth(1).minusMonths(months-1L):due;
    }

    public static LocalDate recurringPeriodEnd(LocalDate due,String frequency) {
        if(due==null)throw new IllegalArgumentException("due date is required");
        String f=frequency==null?"MONTHLY":frequency;
        if("YEARLY".equals(f)||"BIMONTHLY".equals(f)||"MONTHLY".equals(f))
            return due.withDayOfMonth(1).plusMonths(1);
        if("WEEKLY".equals(f))return due.plusWeeks(1);
        return due.plusDays(1);
    }

    /**
     * Monthly recurrence occupancy follows the user's configured budget cycle.
     * Other frequencies retain their established calendar/interval boundaries.
     */
    public static LocalDate recurringPeriodStart(LocalDate due,String frequency,
                                                  int budgetCycleStartDay) {
        if(isMonthly(frequency))
            return BudgetCycle.startFor(due,validBudgetCycleStartDay(budgetCycleStartDay));
        return recurringPeriodStart(due,frequency);
    }

    /** End boundary is exclusive, matching the database range query. */
    public static LocalDate recurringPeriodEnd(LocalDate due,String frequency,
                                                int budgetCycleStartDay) {
        if(isMonthly(frequency)) {
            int startDay=validBudgetCycleStartDay(budgetCycleStartDay);
            LocalDate cycleStart=BudgetCycle.startFor(due,startDay);
            return BudgetCycle.endFor(cycleStart,startDay).plusDays(1);
        }
        return recurringPeriodEnd(due,frequency);
    }

    private static boolean isMonthly(String frequency) {
        return frequency==null||"MONTHLY".equals(frequency);
    }

    private static int validBudgetCycleStartDay(int day) {
        return day>=1&&day<=31?day:1;
    }

    /**
     * Advances a monthly instruction without placing two consecutive charges in the
     * same budget cycle when a short month clamps the cycle boundary (days 29-31).
     * The selected due day is retained unless it lands exactly on the clamped cycle
     * start and would otherwise collide with the next monthly occurrence.
     */
    public static LocalDate nextInBudgetCycle(LocalDate current,String frequency,
                                               LocalDate anchor,int budgetCycleStartDay) {
        if(current==null)throw new IllegalArgumentException("current date is required");
        if(!isMonthly(frequency))return next(current,frequency,anchor);
        int startDay=validBudgetCycleStartDay(budgetCycleStartDay);
        LocalDate aligned=alignAnchorToCurrentDue(current,frequency,anchor,startDay);
        LocalDate normal=next(current,frequency,aligned);
        LocalDate cycleStart=BudgetCycle.startFor(current,startDay);
        if(current.equals(cycleStart)&&aligned.getDayOfMonth()<startDay)
            return BudgetCycle.endFor(cycleStart,startDay).plusDays(1);
        return normal;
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

    /** A future-dated first record must not move the usable baseline beyond today. */
    public static LocalDate notAfterToday(LocalDate value,LocalDate today) {
        if(value==null||today==null)throw new IllegalArgumentException("dates are required");
        return value.isAfter(today)?today:value;
    }

    /**
     * Advances a candidate beyond any billing period that already has a recorded occurrence.
     * Month-based schedules skip the whole month if it already contains a charge.
     */
    public static LocalDate nextAfterLatestRecorded(LocalDate candidate,String frequency,
                                                     LocalDate anchor,LocalDate latestRecorded) {
        if(candidate==null)throw new IllegalArgumentException("candidate date is required");
        if(anchor==null)anchor=candidate;
        if(latestRecorded==null)return candidate;
        String interval=frequency==null?"MONTHLY":frequency;
        boolean monthBased="MONTHLY".equals(interval)||"BIMONTHLY".equals(interval)||
                "YEARLY".equals(interval);
        LocalDate next=candidate;
        while(monthBased
                ? !YearMonth.from(next).isAfter(YearMonth.from(latestRecorded))
                : !next.isAfter(latestRecorded)) {
            next=next(next,interval,anchor);
        }
        return next;
    }

    /** Counts scheduled occurrences from firstDue through inclusiveEnd. */
    public static int countOccurrencesThrough(LocalDate firstDue,LocalDate inclusiveEnd,
                                              String frequency,LocalDate anchor) {
        if(firstDue==null||inclusiveEnd==null)
            throw new IllegalArgumentException("dates are required");
        if(anchor==null)anchor=firstDue;
        if(firstDue.isAfter(inclusiveEnd))return 0;
        int count=0;
        LocalDate due=firstDue;
        while(!due.isAfter(inclusiveEnd)) {
            if(++count>100000)
                throw new IllegalArgumentException("recurring schedule is unexpectedly long");
            LocalDate following=next(due,frequency,anchor);
            if(!following.isAfter(due))
                throw new IllegalArgumentException("recurring schedule did not advance");
            due=following;
        }
        return count;
    }

    /** Returns the last date when exactly count occurrences remain from firstDue. */
    public static LocalDate endDateAfterOccurrences(LocalDate firstDue,String frequency,
                                                     LocalDate anchor,int count) {
        if(firstDue==null)throw new IllegalArgumentException("first due date is required");
        if(count<0)throw new IllegalArgumentException("occurrence count cannot be negative");
        if(anchor==null)anchor=firstDue;
        if(count==0)return firstDue.minusDays(1);
        LocalDate due=firstDue;
        for(int i=1;i<count;i++)due=next(due,frequency,anchor);
        return due;
    }

    /**
     * A frequency change changes how often an instruction is charged, not the
     * calendar period that was originally selected. Prefer the stored boundary;
     * older backups without one can reconstruct it from the original anchor.
     */
    public static LocalDate preservedDurationEndDate(LocalDate storedEndDate,
                                                       LocalDate originalAnchor,int months) {
        return storedEndDate!=null?storedEndDate:durationEndDate(originalAnchor,months);
    }

    /**
     * Editing an old transaction without changing its date must not move the
     * instruction's current anchor backwards to that historical occurrence.
     */
    public static LocalDate anchorAfterTransactionEdit(LocalDate occurrenceDate,
                                                        LocalDate storedAnchor,
                                                        boolean dateChanged) {
        if(occurrenceDate==null)throw new IllegalArgumentException("occurrence date is required");
        return !dateChanged&&storedAnchor!=null?storedAnchor:occurrenceDate;
    }

    /**
     * A rule is automatically ended when its next due date is beyond its previous
     * end date. Reactivate only when the new boundary includes an unoccupied due.
     * A null newEndDate means the rule has no end date.
     */
    public static boolean shouldReactivateAfterEndExtension(boolean currentlyActive,
            LocalDate previousNextDue,LocalDate previousEndDate,LocalDate newEndDate,
            LocalDate firstUnoccupiedDue) {
        if(currentlyActive||previousNextDue==null||previousEndDate==null||
                firstUnoccupiedDue==null)return false;
        if(!previousNextDue.isAfter(previousEndDate))return false;
        return newEndDate==null||!newEndDate.isBefore(firstUnoccupiedDue);
    }

    /** Calculates a total duration measured from the instruction's original start date. */
    public static LocalDate endDateForTotalDuration(LocalDate originalStart,int totalMonths) {
        return durationEndDate(originalStart,totalMonths);
    }

    /**
     * Keeps the originally scheduled slot when only amount/category/note is edited.
     * If the transaction date itself changes, its recurring slot follows the new date.
     */
    public static LocalDate firstDueAfterEditedOccurrence(LocalDate occurrenceDate,
                                                           String frequency,LocalDate anchor) {
        if(occurrenceDate==null)throw new IllegalArgumentException("occurrence date is required");
        return next(occurrenceDate,frequency,anchor==null?occurrenceDate:anchor);
    }

    public static String recurringDueAfterEdit(String previousDue,String transactionDate,
                                                boolean occurrenceDateChanged) {
        // The recurring slot belongs to the schedule. Moving the payment's actual
        // date must not move a BIMONTHLY/YEARLY slot into a neighbouring period.
        return previousDue;
    }

    public static LocalDate durationEndDate(LocalDate anchor,int months) {
        if(anchor==null)throw new IllegalArgumentException("anchor date is required");
        if(months<1||months>600)throw new IllegalArgumentException("duration must be 1..600 months");
        return anchor.plusMonths(months).minusDays(1);
    }

    /**
     * Moves an overdue schedule to its first due date on or after target.
     * Both the number of advances and forward progress are checked so malformed
     * or extremely old schedules cannot keep an activation operation looping forever.
     */
    public static LocalDate advanceToOnOrAfter(LocalDate due,LocalDate target,
            String frequency,LocalDate anchor,int maxAdvances) {
        if(due==null||target==null)
            throw new IllegalArgumentException("due and target dates are required");
        if(maxAdvances<0)
            throw new IllegalArgumentException("maximum advances cannot be negative");
        if(anchor==null)anchor=due;
        int advances=0;
        while(due.isBefore(target)) {
            if(advances>=maxAdvances)
                throw new IllegalStateException("Recurring schedule exceeds its activation safety limit");
            LocalDate following=next(due,frequency,anchor);
            if(!following.isAfter(due))
                throw new IllegalStateException("Recurring schedule did not advance");
            due=following;
            advances++;
        }
        return due;
    }
}
