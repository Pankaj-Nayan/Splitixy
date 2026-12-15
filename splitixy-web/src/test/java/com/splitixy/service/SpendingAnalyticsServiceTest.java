package com.splitixy.service;

import com.splitixy.entity.Expense;
import com.splitixy.entity.ExpenseSplit;
import com.splitixy.entity.GroupMember;
import com.splitixy.entity.GroupMemberId;
import com.splitixy.repository.ExpenseRepository;
import com.splitixy.repository.ExpenseSplitRepository;
import com.splitixy.repository.GroupMemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SpendingAnalyticsServiceTest {

    @Mock
    private ExpenseRepository expenseRepository;
    @Mock
    private ExpenseSplitRepository expenseSplitRepository;
    @Mock
    private GroupMemberRepository groupMemberRepository;

    private SpendingAnalyticsService service;

    @BeforeEach
    void setUp() {
        service = new SpendingAnalyticsService(
                expenseRepository, expenseSplitRepository, groupMemberRepository);
    }

    @Test
    void distinguishesGroupExpensesPaidAndUsersActualSplitShares() {
        LocalDate today = LocalDate.now();
        LocalDate start = today.withDayOfMonth(1);
        List<Expense> expenses = new ArrayList<>();
        List<ExpenseSplit> shares = new ArrayList<>();
        for (int monthOffset = 1; monthOffset <= 5; monthOffset++) {
            LocalDate date = today.minusMonths(monthOffset).withDayOfMonth(10);
            Expense historical = expense(100 + monthOffset, 2, 4,
                    "400.00", "Food & Dining", date);
            expenses.add(historical);
            shares.add(share(historical.getExpenseId(), 4, "400.00"));
        }
        Expense paidExpense = expense(1, 2, 9, "900.00", "Travel", today);
        Expense sharedExpense = expense(2, 2, 4, "1700.00", "Food & Dining", today);
        expenses.add(paidExpense);
        expenses.add(sharedExpense);
        shares.add(share(1, 9, "200.00"));
        shares.add(share(2, 9, "1500.00"));

        prepare(expenses, shares);

        SpendingInsightsDto result = service.analyze(9, start, today, "this-month");

        assertEquals(new BigDecimal("2600.00"), result.getTotalExpenses());
        assertEquals(new BigDecimal("900.00"), result.getTotalPaid());
        assertEquals(new BigDecimal("1700.00"), result.getPersonalShare());
        assertEquals(2, result.getExpenseCount());
        assertEquals("Food & Dining", result.getHighestSpendingCategory());
        assertEquals(new BigDecimal("88.2"), result.getCategories().getFirst().getPercentage());
        assertTrue(result.isSufficientHistory());
        assertTrue(result.getAlerts().stream()
                .anyMatch(alert -> alert.getTitle().contains("larger-than-usual")));
        verify(expenseSplitRepository).findByExpenseIdInAndUserId(
                expenses.stream().map(Expense::getExpenseId).toList(), 9);
    }

    @Test
    void reportsUnavailablePercentChangeWhenComparisonPeriodIsZero() {
        LocalDate today = LocalDate.now();
        LocalDate start = today.withDayOfMonth(1);
        Expense current = expense(1, 2, 4, "120.00", "Shopping", today);
        prepare(List.of(current), List.of(share(1, 4, "120.00")));

        SpendingInsightsDto result = service.analyze(9, start, today, "this-month");

        assertNull(result.getSpendingChangePercent());
        assertTrue(result.getComparisonSummary().contains("percentage change is unavailable"));
        assertFalse(result.isSufficientHistory());
        assertTrue(result.getAlerts().isEmpty());
    }

    @Test
    void excludesDuplicateUserSharesInsteadOfCountingThemTwice() {
        LocalDate today = LocalDate.now();
        Expense current = expense(1, 2, 4, "120.00", "Shopping", today);
        prepare(List.of(current), List.of(
                share(1, 9, "60.00"),
                share(1, 9, "60.00")));

        SpendingInsightsDto result = service.analyze(
                9, today.withDayOfMonth(1), today, "this-month");

        assertEquals(new BigDecimal("0.00"), result.getPersonalShare());
        assertEquals(0, result.getExpenseCount());
        assertTrue(result.isIncompleteShareData());
    }

    @Test
    void rejectsFutureAndOverlongRangesBeforeQueryingExpenses() {
        LocalDate today = LocalDate.now();
        assertThrows(IllegalArgumentException.class,
                () -> service.analyze(9, today, today.plusDays(1), "custom"));
        assertThrows(IllegalArgumentException.class,
                () -> service.analyze(9, today.minusDays(366), today, "custom"));
    }

    private void prepare(List<Expense> expenses, List<ExpenseSplit> shares) {
        GroupMember membership = new GroupMember();
        membership.setId(new GroupMemberId(2, 9));
        when(groupMemberRepository.findByIdUserId(9)).thenReturn(List.of(membership));
        when(expenseRepository
                .findByGroupIdInAndExpenseDateGreaterThanEqualAndExpenseDateLessThan(
                        org.mockito.ArgumentMatchers.eq(List.of(2)),
                        org.mockito.ArgumentMatchers.any(LocalDateTime.class),
                        org.mockito.ArgumentMatchers.any(LocalDateTime.class)))
                .thenReturn(expenses);
        when(expenseSplitRepository.findByExpenseIdInAndUserId(
                org.mockito.ArgumentMatchers.anyList(),
                org.mockito.ArgumentMatchers.eq(9)))
                .thenReturn(shares);
    }

    private Expense expense(
            int id,
            int groupId,
            int payerId,
            String amount,
            String category,
            LocalDate date) {
        Expense expense = new Expense();
        expense.setExpenseId(id);
        expense.setGroupId(groupId);
        expense.setPaidBy(payerId);
        expense.setAmount(new BigDecimal(amount));
        expense.setCategory(category);
        expense.setCurrency("INR");
        expense.setExpenseDate(date.atStartOfDay());
        expense.setDescription("Sample");
        return expense;
    }

    private ExpenseSplit share(int expenseId, int userId, String amount) {
        ExpenseSplit split = new ExpenseSplit();
        split.setExpenseId(expenseId);
        split.setUserId(userId);
        split.setAmountOwed(new BigDecimal(amount));
        return split;
    }
}
