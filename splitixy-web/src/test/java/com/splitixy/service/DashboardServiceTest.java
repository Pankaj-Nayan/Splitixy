package com.splitixy.service;

import com.splitixy.entity.ExpenseGroup;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DashboardServiceTest {

    @Test
    void aggregatesFiguresFromExistingServicesOnly() {
        ExpenseGroupService groups = mock(ExpenseGroupService.class);
        BalanceService balances = mock(BalanceService.class);
        ExpenseService expenses = mock(ExpenseService.class);
        GroupBudgetService budgets = mock(GroupBudgetService.class);
        SpendingAnalyticsService analytics = mock(SpendingAnalyticsService.class);
        RecurringExpenseService recurring = mock(RecurringExpenseService.class);
        DashboardService service = new DashboardService(groups, balances, expenses, budgets, analytics, recurring);

        ExpenseGroup goa = group(1, "Goa", 7);
        ExpenseGroup flat = group(2, "Flat", 9);
        when(groups.getMyGroups(7)).thenReturn(List.of(goa, flat));
        when(balances.calculateDebts(1)).thenReturn(List.of(
                new BalanceService.Debt(1, 8, 7, "Ravi", "Asha", "Goa", new BigDecimal("40.00")),
                new BalanceService.Debt(1, 8, 9, "Ravi", "Meera", "Goa", new BigDecimal("10.00"))));
        when(balances.calculateDebts(2)).thenThrow(new BalanceService.IncompleteExpenseDataException("x"));
        BalanceService.PersonalSummary summary = new BalanceService.PersonalSummary(
                new BigDecimal("100.00"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("40.00"), new BigDecimal("40.00"), false);
        when(balances.calculatePersonalSummary(7)).thenReturn(summary);
        when(expenses.getPersonalHistory(7)).thenReturn(List.of(
                item(3, 1, "Goa", "Dinner", LocalDateTime.of(2026, 12, 5, 0, 0)),
                item(2, 1, "Goa", "Villa", LocalDateTime.of(2026, 12, 2, 0, 0))));
        when(budgets.getBudgets(any(), eq(7))).thenReturn(List.of());
        when(analytics.analyze(eq(7), any(), any(), eq("last-6-months"))).thenReturn(null);

        DashboardService.Dashboard dashboard = service.build(7);

        assertEquals(summary, dashboard.summary());
        assertEquals(1, dashboard.debts().size());
        assertTrue(dashboard.accountingIncomplete());
        assertEquals(java.util.Set.of(1), dashboard.manageableGroupIds());
        assertEquals(2, dashboard.recentExpenses().size());
        assertEquals("Goa", dashboard.groupActivity().getFirst().groupName());
        assertEquals(2, dashboard.groupActivity().getFirst().expenseCount());
        assertEquals("Dinner", dashboard.groupActivity().getFirst().lastDescription());
        assertEquals(0, dashboard.groupActivity().get(1).expenseCount());
    }

    private ExpenseGroup group(int id, String name, int creator) {
        ExpenseGroup group = new ExpenseGroup();
        group.setGroupId(id);
        group.setGroupName(name);
        group.setCreatedBy(creator);
        return group;
    }

    private ExpenseHistoryItem item(int id, int groupId, String group, String description, LocalDateTime date) {
        return new ExpenseHistoryItem(id, groupId, group, description, new BigDecimal("10.00"), "INR",
                null, date, "EQUAL", "Asha", null, List.of());
    }
}
