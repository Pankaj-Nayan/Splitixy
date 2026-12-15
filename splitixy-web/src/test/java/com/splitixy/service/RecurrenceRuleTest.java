package com.splitixy.service;

import com.splitixy.entity.RecurringExpense;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static com.splitixy.entity.RecurringExpense.Frequency.DAILY;
import static com.splitixy.entity.RecurringExpense.Frequency.MONTHLY;
import static com.splitixy.entity.RecurringExpense.Frequency.WEEKLY;
import static com.splitixy.entity.RecurringExpense.Frequency.YEARLY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RecurrenceRuleTest {

    @Test
    void monthEndDatesClampWithoutDrifting() {
        LocalDate anchor = LocalDate.of(2027, 1, 31);
        assertEquals(LocalDate.of(2027, 1, 31), RecurrenceRule.occurrence(MONTHLY, 1, anchor, 0));
        assertEquals(LocalDate.of(2027, 2, 28), RecurrenceRule.occurrence(MONTHLY, 1, anchor, 1));
        assertEquals(LocalDate.of(2027, 3, 31), RecurrenceRule.occurrence(MONTHLY, 1, anchor, 2));
        assertEquals(LocalDate.of(2027, 4, 30), RecurrenceRule.occurrence(MONTHLY, 1, anchor, 3));
        assertEquals(LocalDate.of(2028, 2, 29), RecurrenceRule.occurrence(MONTHLY, 1, anchor, 13));
    }

    @Test
    void leapDayYearlyFallsBackToTheTwentyEighth() {
        LocalDate anchor = LocalDate.of(2028, 2, 29);
        assertEquals(LocalDate.of(2029, 2, 28), RecurrenceRule.occurrence(YEARLY, 1, anchor, 1));
        assertEquals(LocalDate.of(2032, 2, 29), RecurrenceRule.occurrence(YEARLY, 1, anchor, 4));
    }

    @Test
    void intervalsMultiplyTheStep() {
        LocalDate anchor = LocalDate.of(2026, 12, 1);
        assertEquals(LocalDate.of(2026, 12, 15), RecurrenceRule.occurrence(WEEKLY, 2, anchor, 1));
        assertEquals(LocalDate.of(2027, 3, 1), RecurrenceRule.occurrence(MONTHLY, 3, anchor, 1));
        assertEquals(LocalDate.of(2026, 12, 4), RecurrenceRule.occurrence(DAILY, 3, anchor, 1));
        assertThrows(IllegalArgumentException.class, () -> RecurrenceRule.occurrence(DAILY, 0, anchor, 1));
    }

    @Test
    void firstIndexOnOrAfterFindsTheNextDueDate() {
        LocalDate anchor = LocalDate.of(2026, 1, 31);
        assertEquals(0, RecurrenceRule.firstIndexOnOrAfter(MONTHLY, 1, anchor, LocalDate.of(2026, 1, 1)));
        assertEquals(0, RecurrenceRule.firstIndexOnOrAfter(MONTHLY, 1, anchor, anchor));
        // 28 Feb is index 1; 1 Mar needs 31 Mar (index 2).
        assertEquals(1, RecurrenceRule.firstIndexOnOrAfter(MONTHLY, 1, anchor, LocalDate.of(2026, 2, 28)));
        assertEquals(2, RecurrenceRule.firstIndexOnOrAfter(MONTHLY, 1, anchor, LocalDate.of(2026, 3, 1)));
        assertEquals(365, RecurrenceRule.firstIndexOnOrAfter(DAILY, 1, LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1)));
        assertEquals(1, RecurrenceRule.firstIndexOnOrAfter(WEEKLY, 1, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2)));
    }

    @Test
    void describesTheRule() {
        assertEquals("Every month on day 31 (or the month's last day)",
                RecurrenceRule.describe(MONTHLY, 1, LocalDate.of(2027, 1, 31)));
        assertEquals("Every 2 weeks on Tuesday", RecurrenceRule.describe(WEEKLY, 2, LocalDate.of(2026, 12, 15)));
        assertEquals("Every day", RecurrenceRule.describe(RecurringExpense.Frequency.DAILY, 1, LocalDate.of(2026, 12, 15)));
    }
}
