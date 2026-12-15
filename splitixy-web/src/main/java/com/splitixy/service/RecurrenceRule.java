package com.splitixy.service;

import com.splitixy.entity.RecurringExpense;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure date arithmetic for recurring schedules. Occurrence {@code k} is always computed from the
 * anchor date, never from the previous occurrence, so a schedule anchored on the 31st gives
 * 28/29 Feb and then 31 Mar again, and one anchored on 29 Feb gives 28 Feb in common years.
 */
public final class RecurrenceRule {

    private RecurrenceRule() {
    }

    public static LocalDate occurrence(RecurringExpense.Frequency frequency, int interval, LocalDate anchor, long index) {
        if (index < 0 || interval < 1) {
            throw new IllegalArgumentException("Invalid recurrence");
        }
        long step = index * interval;
        return switch (frequency) {
            case DAILY -> anchor.plusDays(step);
            case WEEKLY -> anchor.plusWeeks(step);
            case MONTHLY -> anchor.plusMonths(step);
            case YEARLY -> anchor.plusYears(step);
        };
    }

    /** Smallest index whose date is on or after {@code notBefore}. */
    public static int firstIndexOnOrAfter(RecurringExpense.Frequency frequency, int interval, LocalDate anchor,
                                          LocalDate notBefore) {
        if (!notBefore.isAfter(anchor)) {
            return 0;
        }
        // Estimate, then correct: avoids walking thousands of daily steps.
        long days = java.time.temporal.ChronoUnit.DAYS.between(anchor, notBefore);
        long estimate = switch (frequency) {
            case DAILY -> days / interval;
            case WEEKLY -> days / (7L * interval);
            case MONTHLY -> java.time.temporal.ChronoUnit.MONTHS.between(anchor, notBefore) / interval;
            case YEARLY -> java.time.temporal.ChronoUnit.YEARS.between(anchor, notBefore) / interval;
        };
        long index = Math.max(0, estimate - 1);
        while (occurrence(frequency, interval, anchor, index).isBefore(notBefore)) {
            index++;
        }
        return Math.toIntExact(index);
    }

    public static List<LocalDate> upcoming(RecurringExpense schedule, int count) {
        List<LocalDate> dates = new ArrayList<>();
        if (schedule.getStatus() != RecurringExpense.Status.ACTIVE || schedule.getNextOccurrenceDate() == null) {
            return dates;
        }
        for (int i = 0; i < count; i++) {
            LocalDate date = occurrence(schedule.getFrequency(), schedule.getIntervalCount(),
                    schedule.getAnchorDate(), (long) schedule.getNextIndex() + i);
            if (schedule.getEndDate() != null && date.isAfter(schedule.getEndDate())) {
                break;
            }
            dates.add(date);
        }
        return dates;
    }

    public static String describe(RecurringExpense.Frequency frequency, int interval, LocalDate anchor) {
        String unit = switch (frequency) {
            case DAILY -> "day";
            case WEEKLY -> "week";
            case MONTHLY -> "month";
            case YEARLY -> "year";
        };
        String every = interval == 1 ? "Every " + unit : "Every " + interval + " " + unit + "s";
        return switch (frequency) {
            case DAILY -> every;
            case WEEKLY -> every + " on " + capitalise(anchor.getDayOfWeek().name());
            case MONTHLY -> every + " on day " + anchor.getDayOfMonth()
                    + (anchor.getDayOfMonth() > 28 ? " (or the month's last day)" : "");
            case YEARLY -> every + " on " + anchor.getDayOfMonth() + " "
                    + capitalise(anchor.getMonth().name());
        };
    }

    private static String capitalise(String value) {
        return value.charAt(0) + value.substring(1).toLowerCase(java.util.Locale.ROOT);
    }
}
