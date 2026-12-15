package com.splitixy.service;

import com.splitixy.entity.BudgetAlert;
import com.splitixy.entity.BudgetCategory;
import com.splitixy.entity.Expense;
import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.GroupBudget;
import com.splitixy.repository.BudgetAlertRepository;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.ExpenseRepository;
import com.splitixy.repository.GroupBudgetRepository;
import com.splitixy.repository.GroupMemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GroupBudgetServiceTest {

    @Mock
    private GroupBudgetRepository budgetRepository;
    @Mock
    private ExpenseGroupRepository groupRepository;
    @Mock
    private GroupMemberRepository memberRepository;
    @Mock
    private ExpenseRepository expenseRepository;
    @Mock
    private BudgetAlertRepository alertRepository;

    private GroupBudgetService budgetService;
    private ExpenseGroup group;

    @BeforeEach
    void setUp() {
        budgetService = new GroupBudgetService(
                budgetRepository,
                groupRepository,
                memberRepository,
                expenseRepository,
                alertRepository);
        group = new ExpenseGroup();
        group.setGroupId(12);
        group.setCreatedBy(7);
        lenient().when(groupRepository.findByIdForUpdate(12)).thenReturn(Optional.of(group));
        lenient().when(groupRepository.findById(12)).thenReturn(Optional.of(group));
        lenient().when(memberRepository.existsById(any())).thenReturn(true);
    }

    @Test
    void createsBudgetWithUnallocatedRemainderAndCategoryAllocations() {
        when(budgetRepository.existsOverlappingBudget(
                12, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31), null))
                .thenReturn(false);
        when(budgetRepository.save(any(GroupBudget.class))).thenAnswer(invocation -> {
            GroupBudget budget = invocation.getArgument(0);
            budget.setBudgetId(40);
            return budget;
        });

        GroupBudget created = budgetService.createBudget(
                12,
                7,
                new GroupBudgetService.BudgetInput(
                        "January",
                        new BigDecimal("1000"),
                        LocalDate.of(2026, 1, 1),
                        LocalDate.of(2026, 1, 31),
                        null,
                        List.of(
                                new GroupBudgetService.CategoryInput(
                                        "Food", new BigDecimal("400")),
                                new GroupBudgetService.CategoryInput(
                                        "Travel", new BigDecimal("300")))));

        assertEquals(40, created.getBudgetId());
        assertEquals(2, created.getCategories().size());
        assertEquals(new BigDecimal("1000.00"), created.getTotalAmount());
        assertEquals(new BigDecimal("700.00"), created.getCategories().stream()
                .map(BudgetCategory::getAllocatedAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    @Test
    void rejectsNegativeAmountsInvalidDatesAndAllocationsOverTotal() {
        assertThrows(IllegalArgumentException.class, () -> budgetService.createBudget(
                12, 7, input(new BigDecimal("-1"), LocalDate.now())));
        assertThrows(IllegalArgumentException.class, () -> budgetService.createBudget(
                12,
                7,
                new GroupBudgetService.BudgetInput(
                        "Invalid range",
                        new BigDecimal("100"),
                        LocalDate.now(),
                        LocalDate.now(),
                        null,
                        List.of())));
        assertThrows(IllegalArgumentException.class, () -> budgetService.createBudget(
                12,
                7,
                new GroupBudgetService.BudgetInput(
                        "Over-allocated",
                        new BigDecimal("100"),
                        LocalDate.now(),
                        LocalDate.now().plusDays(1),
                        null,
                        List.of(new GroupBudgetService.CategoryInput(
                                "Food", new BigDecimal("101"))))));
        assertThrows(IllegalArgumentException.class, () -> budgetService.createBudget(
                12,
                7,
                new GroupBudgetService.BudgetInput(
                        "Negative allocation",
                        new BigDecimal("100"),
                        LocalDate.now(),
                        LocalDate.now().plusDays(1),
                        null,
                        List.of(new GroupBudgetService.CategoryInput(
                                "Food", new BigDecimal("-0.001"))))));
        verify(budgetRepository, never()).save(any(GroupBudget.class));
    }

    @Test
    void onlyGroupCreatorCanCreateBudget() {
        assertThrows(IllegalArgumentException.class, () -> budgetService.createBudget(
                12, 8, input(new BigDecimal("100"), LocalDate.now())));
        verify(budgetRepository, never()).save(any(GroupBudget.class));
    }

    @Test
    void summaryUsesActualExpenseAmountsAndSelectedDateRange() {
        LocalDate start = LocalDate.now().minusDays(2);
        LocalDate end = LocalDate.now();
        GroupBudget budget = budget(55, start, end, "1000");
        BudgetCategory food = new BudgetCategory();
        food.setCategoryName("Food");
        food.setAllocatedAmount(new BigDecimal("500.00"));
        food.setBudget(budget);
        budget.replaceCategories(List.of(food));
        when(budgetRepository.findForUpdate(55, 12)).thenReturn(Optional.of(budget));
        when(expenseRepository
                .findByGroupIdAndExpenseDateGreaterThanEqualAndExpenseDateLessThan(
                        12, start.atStartOfDay(), end.plusDays(1).atStartOfDay()))
                .thenReturn(List.of(expense("450", "food"), expense("100", "Travel")));
        when(alertRepository.findByBudget_BudgetIdAndThresholdPercent(anyInt(), anyInt()))
                .thenReturn(Optional.empty());

        GroupBudgetSummary summary = budgetService.getSummary(12, 55, 8);

        assertEquals(new BigDecimal("550.00"), summary.spent());
        assertEquals(new BigDecimal("450.00"), summary.remaining());
        assertEquals(new BigDecimal("55.00"), summary.percentConsumed());
        assertEquals(new BigDecimal("450.00"), summary.categories().get(0).spent());
        assertEquals("Unallocated / Other", summary.categories().get(1).name());
        assertEquals(new BigDecimal("500.00"), summary.categories().get(1).allocated());
        assertEquals(new BigDecimal("100.00"), summary.categories().get(1).spent());
        verify(expenseRepository).findByGroupIdAndExpenseDateGreaterThanEqualAndExpenseDateLessThan(
                12, start.atStartOfDay(), end.plusDays(1).atStartOfDay());
        verify(alertRepository).save(any(BudgetAlert.class));
    }

    @Test
    void reachedThresholdIsRecordedOnceAndFallsInactiveWhenSpendingDrops() {
        LocalDate start = LocalDate.now().minusDays(1);
        LocalDate end = LocalDate.now().plusDays(1);
        GroupBudget budget = budget(56, start, end, "100");
        when(budgetRepository.findForUpdate(56, 12)).thenReturn(Optional.of(budget));
        when(expenseRepository
                .findByGroupIdAndExpenseDateGreaterThanEqualAndExpenseDateLessThan(
                        12, start.atStartOfDay(), end.plusDays(1).atStartOfDay()))
                .thenReturn(List.of(expense("100", "Food")))
                .thenReturn(List.of());
        when(alertRepository.findByBudget_BudgetIdAndThresholdPercent(56, 50))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(alert(budget, 50, true)));
        when(alertRepository.findByBudget_BudgetIdAndThresholdPercent(56, 75))
                .thenReturn(Optional.empty());
        when(alertRepository.findByBudget_BudgetIdAndThresholdPercent(56, 90))
                .thenReturn(Optional.empty());
        when(alertRepository.findByBudget_BudgetIdAndThresholdPercent(56, 100))
                .thenReturn(Optional.empty());

        GroupBudgetSummary reached = budgetService.getSummary(12, 56, 7);
        GroupBudgetSummary reduced = budgetService.getSummary(12, 56, 7);

        assertEquals("Fully used", reached.status());
        assertEquals(4, reached.activeAlerts().size());
        assertEquals(0, reduced.activeAlerts().size());
        ArgumentCaptor<BudgetAlert> alertCaptor = ArgumentCaptor.forClass(BudgetAlert.class);
        verify(alertRepository, atLeastOnce()).save(alertCaptor.capture());
        assertEquals(false, alertCaptor.getAllValues().get(
                alertCaptor.getAllValues().size() - 1).isActive());
    }

    @Test
    void memberCannotReadBudgetFromAnotherGroup() {
        when(memberRepository.existsById(any())).thenReturn(false);

        assertThrows(IllegalArgumentException.class,
                () -> budgetService.getSummary(12, 55, 99));
        verify(budgetRepository, never()).findForUpdate(anyInt(), anyInt());
        verifyNoInteractions(expenseRepository);
    }

    @Test
    void liveTotalsFollowInRangeExpenseCreateUpdateDeleteAndExcludeOtherDatesAndGroups() {
        LocalDate start = LocalDate.now().minusDays(1);
        LocalDate end = LocalDate.now().plusDays(2);
        GroupBudget budget = budget(57, start, end, "200000");
        when(budgetRepository.findForUpdate(57, 12)).thenReturn(Optional.of(budget));
        List<Expense> storedExpenses = new ArrayList<>();
        Expense beforePeriod = expense("1800", null);
        beforePeriod.setGroupId(12);
        beforePeriod.setExpenseDate(start.minusDays(1).atStartOfDay());
        Expense otherGroup = expense("9000", null);
        otherGroup.setGroupId(13);
        otherGroup.setExpenseDate(start.plusDays(1).atStartOfDay());
        storedExpenses.add(beforePeriod);
        storedExpenses.add(otherGroup);
        when(expenseRepository
                .findByGroupIdAndExpenseDateGreaterThanEqualAndExpenseDateLessThan(
                        eq(12), eq(start.atStartOfDay()), eq(end.plusDays(1).atStartOfDay())))
                .thenAnswer(invocation -> storedExpenses.stream()
                        .filter(expense -> expense.getGroupId().equals(invocation.getArgument(0)))
                        .filter(expense -> !expense.getExpenseDate()
                                .isBefore(invocation.getArgument(1)))
                        .filter(expense -> expense.getExpenseDate()
                                .isBefore(invocation.getArgument(2)))
                        .toList());
        when(alertRepository.findByBudget_BudgetIdAndThresholdPercent(anyInt(), anyInt()))
                .thenReturn(Optional.empty());

        GroupBudgetSummary outsideOnly = budgetService.getSummary(12, 57, 7);
        Expense withinPeriod = expense("500", "Food");
        withinPeriod.setGroupId(12);
        withinPeriod.setExpenseDate(start.atStartOfDay());
        storedExpenses.add(withinPeriod);

        GroupBudgetSummary created = budgetService.getSummary(12, 57, 7);
        withinPeriod.setAmount(new BigDecimal("800.00"));
        GroupBudgetSummary updated = budgetService.getSummary(12, 57, 7);
        storedExpenses.remove(withinPeriod);
        GroupBudgetSummary deleted = budgetService.getSummary(12, 57, 7);

        assertEquals(new BigDecimal("0.00"), outsideOnly.spent());
        assertEquals(new BigDecimal("200000.00"), outsideOnly.remaining());
        assertEquals(new BigDecimal("0.00"), outsideOnly.percentConsumed());
        assertEquals(new BigDecimal("500.00"), created.spent());
        assertEquals(new BigDecimal("199500.00"), created.remaining());
        assertEquals(new BigDecimal("0.25"), created.percentConsumed());
        assertEquals(new BigDecimal("800.00"), updated.spent());
        assertEquals(new BigDecimal("199200.00"), updated.remaining());
        assertEquals(new BigDecimal("0.40"), updated.percentConsumed());
        assertEquals(new BigDecimal("0.00"), deleted.spent());
        assertEquals(new BigDecimal("200000.00"), deleted.remaining());
        assertEquals(new BigDecimal("0.00"), deleted.percentConsumed());
    }

    @Test
    void includesExpensesThroughoutTheEndDate() {
        LocalDate start = LocalDate.now().minusDays(2);
        LocalDate end = LocalDate.now().minusDays(1);
        GroupBudget budget = budget(58, start, end, "2000");
        when(budgetRepository.findForUpdate(58, 12)).thenReturn(Optional.of(budget));
        Expense lastDayExpense = expense("250", "Food");
        lastDayExpense.setExpenseDate(end.atTime(23, 59, 59));
        when(expenseRepository
                .findByGroupIdAndExpenseDateGreaterThanEqualAndExpenseDateLessThan(
                        12, start.atStartOfDay(), end.plusDays(1).atStartOfDay()))
                .thenReturn(List.of(lastDayExpense));

        GroupBudgetSummary summary = budgetService.getSummary(12, 58, 7);

        assertEquals(new BigDecimal("250.00"), summary.spent());
        assertEquals(new BigDecimal("1750.00"), summary.remaining());
        assertEquals(new BigDecimal("12.50"), summary.percentConsumed());
    }

    private GroupBudgetService.BudgetInput input(BigDecimal amount, LocalDate start) {
        return new GroupBudgetService.BudgetInput(
                "Budget", amount, start, start.plusDays(1), null, List.of());
    }

    private GroupBudget budget(
            Integer id,
            LocalDate start,
            LocalDate end,
            String total) {
        GroupBudget budget = new GroupBudget();
        budget.setBudgetId(id);
        budget.setGroup(group);
        budget.setCreatedBy(7);
        budget.setBudgetName("Budget");
        budget.setTotalAmount(new BigDecimal(total).setScale(2));
        budget.setStartDate(start);
        budget.setEndDate(end);
        return budget;
    }

    private Expense expense(String amount, String category) {
        Expense expense = new Expense();
        expense.setAmount(new BigDecimal(amount));
        expense.setCategory(category);
        expense.setExpenseDate(LocalDateTime.now().minusHours(1));
        return expense;
    }

    private BudgetAlert alert(GroupBudget budget, int threshold, boolean active) {
        BudgetAlert alert = new BudgetAlert();
        alert.setBudget(budget);
        alert.setThresholdPercent(threshold);
        alert.setActive(active);
        return alert;
    }
}
