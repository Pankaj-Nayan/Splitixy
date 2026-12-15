package com.splitixy.service;

import com.splitixy.entity.BudgetAlert;
import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.GroupBudget;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NotificationServiceTest {

    private final ExpenseGroupService groups = mock(ExpenseGroupService.class);
    private final BalanceService balances = mock(BalanceService.class);
    private final GroupBudgetService budgets = mock(GroupBudgetService.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<NotificationService.NotificationSource> sources = mock(ObjectProvider.class);
    private final NotificationService service = new NotificationService(groups, balances, budgets, sources);

    @Test
    void reportsDebtsInBothDirectionsAndIncompleteGroups() {
        when(sources.orderedStream()).thenReturn(Stream.empty());
        when(groups.getMyGroups(1)).thenReturn(List.of(group(10, "Goa"), group(11, "Flat")));
        when(balances.calculateDebts(10)).thenReturn(List.of(
                new BalanceService.Debt(10, 1, 2, "Me", "Ravi", "Goa", new BigDecimal("300.00")),
                new BalanceService.Debt(10, 3, 1, "Meera", "Me", "Goa", new BigDecimal("120.00")),
                new BalanceService.Debt(10, 3, 2, "Meera", "Ravi", "Goa", new BigDecimal("50.00"))));
        when(balances.calculateDebts(11)).thenThrow(
                new BalanceService.IncompleteExpenseDataException("broken"));
        when(budgets.getBudgets(10, 1)).thenReturn(List.of());
        when(budgets.getBudgets(11, 1)).thenReturn(List.of());

        List<NotificationService.Notification> result = service.forUser(1);

        assertEquals(3, result.size());
        assertEquals(NotificationService.Severity.DANGER, result.getFirst().severity());
        assertTrue(result.stream().anyMatch(n -> n.title().equals("You owe Ravi")
                && n.amount().compareTo(new BigDecimal("300.00")) == 0));
        assertTrue(result.stream().anyMatch(n -> n.title().equals("Meera owes you")));
    }

    @Test
    void reportsHighestActiveAlertOfCurrentBudgetsOnly() {
        when(sources.orderedStream()).thenReturn(Stream.empty());
        when(groups.getMyGroups(1)).thenReturn(List.of(group(10, "Goa")));
        when(balances.calculateDebts(10)).thenReturn(List.of());
        GroupBudget current = budget(5, LocalDate.now().minusDays(2), LocalDate.now().plusDays(2));
        GroupBudget past = budget(6, LocalDate.now().minusDays(30), LocalDate.now().minusDays(10));
        when(budgets.getBudgets(10, 1)).thenReturn(List.of(current, past));
        when(budgets.getSummary(10, 5, 1)).thenReturn(new GroupBudgetSummary(
                current, new BigDecimal("950.00"), new BigDecimal("50.00"), new BigDecimal("95.00"),
                BigDecimal.ZERO, "Critical", false, true, List.of(), List.of(), List.of(),
                List.of(alert(75), alert(90))));

        List<NotificationService.Notification> result = service.forUser(1);

        assertEquals(1, result.size());
        assertEquals("Trip has reached 90%", result.getFirst().title());
        assertEquals("/group/10/budgets/5", result.getFirst().href());
    }

    private ExpenseGroup group(int id, String name) {
        ExpenseGroup group = new ExpenseGroup();
        group.setGroupId(id);
        group.setGroupName(name);
        return group;
    }

    private GroupBudget budget(int id, LocalDate start, LocalDate end) {
        GroupBudget budget = new GroupBudget();
        budget.setBudgetId(id);
        budget.setBudgetName("Trip");
        budget.setStartDate(start);
        budget.setEndDate(end);
        budget.setTotalAmount(new BigDecimal("1000.00"));
        return budget;
    }

    private BudgetAlert alert(int threshold) {
        BudgetAlert alert = new BudgetAlert();
        alert.setThresholdPercent(threshold);
        alert.setActive(true);
        return alert;
    }
}
