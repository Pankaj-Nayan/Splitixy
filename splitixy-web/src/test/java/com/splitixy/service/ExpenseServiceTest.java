package com.splitixy.service;

import com.splitixy.entity.Expense;
import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.ExpenseSplit;
import com.splitixy.entity.GroupMember;
import com.splitixy.entity.GroupMemberId;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.ExpenseRepository;
import com.splitixy.repository.ExpenseSplitRepository;
import com.splitixy.repository.GroupMemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ExpenseServiceTest {

    @Mock
    private ExpenseRepository expenseRepository;
    @Mock
    private ExpenseSplitRepository expenseSplitRepository;
    @Mock
    private GroupMemberRepository groupMemberRepository;
    @Mock
    private ExpenseGroupRepository expenseGroupRepository;
    @Mock
    private UserService userService;

    private ExpenseService expenseService;

    @BeforeEach
    void setUp() {
        expenseService = new ExpenseService(
                expenseRepository,
                expenseSplitRepository,
                groupMemberRepository,
                expenseGroupRepository,
                userService);
        lenient().when(groupMemberRepository.findByIdGroupId(10))
                .thenReturn(List.of(member(1), member(2)));
    }

    @Test
    void equalSplitPreservesTotalAndUsesSelectedPayer() {
        Expense expense = expense("1500.00", 1);
        mockExpenseSave();

        expenseService.createExpense(expense, "EQUAL", Map.of());

        assertEquals(1, expense.getPaidBy());
        assertEquals(new BigDecimal("1500.00"), expense.getAmount());
        ArgumentCaptor<ExpenseSplit> splits = ArgumentCaptor.forClass(ExpenseSplit.class);
        verify(expenseSplitRepository, times(2)).save(splits.capture());
        assertEquals(
                List.of(new BigDecimal("750.00"), new BigDecimal("750.00")),
                splits.getAllValues().stream().map(ExpenseSplit::getAmountOwed).toList());
        assertEquals(150000L, splits.getAllValues().stream()
                .map(ExpenseSplit::getAmountOwed)
                .map(amount -> amount.movePointRight(2).longValueExact())
                .mapToLong(Long::longValue)
                .sum());
    }

    @Test
    void normalizesOptionalCategoryWithoutChangingExpenseAmountOrShares() {
        Expense expense = expense("100.00", 1);
        expense.setCategory("  Food  ");
        mockExpenseSave();

        Expense saved = expenseService.createExpense(expense, "EQUAL", Map.of());

        assertEquals("Food", saved.getCategory());
        assertEquals(new BigDecimal("100.00"), saved.getAmount());
        verify(expenseSplitRepository, times(2)).save(any(ExpenseSplit.class));
    }

    @Test
    void updatingExpenseReplacesSplitsAndPersistsNewGroupAndDate() {
        Expense existing = expense("500.00", 1);
        existing.setExpenseId(33);
        existing.setCreatedBy(1);
        when(groupMemberRepository.existsById(any())).thenReturn(true);
        when(expenseRepository.findById(33)).thenReturn(Optional.of(existing));
        when(expenseGroupRepository.findById(10)).thenReturn(Optional.of(group(10, 1)));
        when(expenseRepository.save(any(Expense.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        Expense updated = expense("800.00", 1);
        updated.setExpenseDate(java.time.LocalDate.of(2026, 12, 17).atStartOfDay());
        updated.setCategory("Food");

        Expense saved = expenseService.updateExpense(33, 1, updated, "EQUAL", Map.of());

        assertEquals(33, saved.getExpenseId());
        assertEquals(new BigDecimal("800.00"), saved.getAmount());
        assertEquals(java.time.LocalDate.of(2026, 12, 17).atStartOfDay(),
                saved.getExpenseDate());
        assertEquals("Food", saved.getCategory());
        verify(expenseSplitRepository).deleteByExpenseId(33);
        verify(expenseSplitRepository, times(2)).save(any(ExpenseSplit.class));
    }

    @Test
    void deletingExpenseRemovesItsSplitsAndExpenseRecord() {
        Expense existing = expense("800.00", 1);
        existing.setExpenseId(33);
        existing.setCreatedBy(1);
        when(groupMemberRepository.existsById(any())).thenReturn(true);
        when(expenseRepository.findById(33)).thenReturn(Optional.of(existing));
        when(expenseGroupRepository.findById(10)).thenReturn(Optional.of(group(10, 1)));

        expenseService.deleteExpense(33, 1);

        verify(expenseSplitRepository).deleteByExpenseId(33);
        verify(expenseRepository).delete(existing);
    }

    @Test
    void changingExpenseGroupPersistsNewGroupAndRebuildsSplitsForItsMembers() {
        Expense existing = expense("500.00", 1);
        existing.setExpenseId(33);
        existing.setCreatedBy(1);
        when(expenseRepository.findById(33)).thenReturn(Optional.of(existing));
        when(expenseGroupRepository.findById(10)).thenReturn(Optional.of(group(10, 1)));
        when(groupMemberRepository.existsById(any())).thenReturn(true);
        when(groupMemberRepository.findByIdGroupId(20))
                .thenReturn(List.of(member(20, 1), member(20, 3)));
        when(expenseRepository.save(any(Expense.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        Expense updated = expense("500.00", 1);
        updated.setGroupId(20);

        Expense saved = expenseService.updateExpense(33, 1, updated, "EQUAL", Map.of());

        assertEquals(20, saved.getGroupId());
        verify(expenseSplitRepository).deleteByExpenseId(33);
        verify(expenseSplitRepository, times(2)).save(any(ExpenseSplit.class));
    }

    @Test
    void equalSplitAllocatesRemainderCentsExactly() {
        when(groupMemberRepository.findByIdGroupId(10))
                .thenReturn(List.of(member(1), member(2), member(3)));
        mockExpenseSave();

        expenseService.createExpense(expense("10.00", 1), "EQUAL", Map.of());

        ArgumentCaptor<ExpenseSplit> splits = ArgumentCaptor.forClass(ExpenseSplit.class);
        verify(expenseSplitRepository, times(3)).save(splits.capture());
        assertEquals(
                List.of(
                        new BigDecimal("3.34"),
                        new BigDecimal("3.33"),
                        new BigDecimal("3.33")),
                splits.getAllValues().stream().map(ExpenseSplit::getAmountOwed).toList());
    }

    @Test
    void equalSplitUsesOnlyExplicitlySelectedParticipants() {
        when(groupMemberRepository.findByIdGroupId(10))
                .thenReturn(List.of(member(1), member(2), member(3)));
        mockExpenseSave();

        expenseService.createExpense(
                expense("10.00", 1), "EQUAL", Map.of(), Set.of(1, 3));

        ArgumentCaptor<ExpenseSplit> splits = ArgumentCaptor.forClass(ExpenseSplit.class);
        verify(expenseSplitRepository, times(2)).save(splits.capture());
        assertEquals(List.of(1, 3),
                splits.getAllValues().stream().map(ExpenseSplit::getUserId).toList());
        assertEquals(
                List.of(new BigDecimal("5.00"), new BigDecimal("5.00")),
                splits.getAllValues().stream().map(ExpenseSplit::getAmountOwed).toList());
    }

    @Test
    void customSplitPersistsProvidedSharesAndRejectsIncorrectTotals() {
        Expense expense = expense("100.00", 2);
        mockExpenseSave();
        expenseService.createExpense(
                expense,
                "CUSTOM",
                Map.of(1, new BigDecimal("25.00"), 2, new BigDecimal("75.00")));

        ArgumentCaptor<ExpenseSplit> splits = ArgumentCaptor.forClass(ExpenseSplit.class);
        verify(expenseSplitRepository, times(2)).save(splits.capture());
        assertEquals(new BigDecimal("100.00"), splits.getAllValues().stream()
                .map(ExpenseSplit::getAmountOwed)
                .reduce(BigDecimal.ZERO, BigDecimal::add));

        reset(expenseRepository, expenseSplitRepository);
        assertThrows(IllegalArgumentException.class, () -> expenseService.createExpense(
                expense("100.00", 2),
                "CUSTOM",
                Map.of(1, new BigDecimal("24.99"), 2, new BigDecimal("75.00"))));
        verify(expenseRepository, never()).save(any(Expense.class));
        verify(expenseSplitRepository, never()).save(any(ExpenseSplit.class));
    }

    @Test
    void existingCustomSplitFlowStillAllowsOmittedZeroShares() {
        mockExpenseSave();

        expenseService.createExpense(
                expense("100.00", 1),
                "CUSTOM",
                Map.of(1, new BigDecimal("100.00")));

        ArgumentCaptor<ExpenseSplit> split = ArgumentCaptor.forClass(ExpenseSplit.class);
        verify(expenseSplitRepository).save(split.capture());
        assertEquals(1, split.getValue().getUserId());
        assertEquals(new BigDecimal("100.00"), split.getValue().getAmountOwed());
    }

    @Test
    void rejectsPayerOrShareOutsideGroup() {
        assertThrows(IllegalArgumentException.class, () -> expenseService.createExpense(
                expense("10.00", 99),
                "EQUAL",
                Map.of()));
        assertThrows(IllegalArgumentException.class, () -> expenseService.createExpense(
                expense("10.00", 1),
                "CUSTOM",
                Map.of(99, new BigDecimal("10.00"))));
    }

    @Test
    void customSharesMustMatchTheSelectedParticipants() {
        assertThrows(IllegalArgumentException.class, () -> expenseService.createExpense(
                expense("100.00", 1),
                "CUSTOM",
                Map.of(1, new BigDecimal("50.00"), 2, new BigDecimal("50.00")),
                Set.of(1)));
        verify(expenseRepository, never()).save(any(Expense.class));
    }

    private GroupMember member(int userId) {
        return member(10, userId);
    }

    private GroupMember member(int groupId, int userId) {
        GroupMember member = new GroupMember();
        member.setId(new GroupMemberId(groupId, userId));
        return member;
    }

    private ExpenseGroup group(int groupId, int creatorId) {
        ExpenseGroup group = new ExpenseGroup();
        group.setGroupId(groupId);
        group.setCreatedBy(creatorId);
        return group;
    }

    private Expense expense(String amount, int payerId) {
        Expense expense = new Expense();
        expense.setGroupId(10);
        expense.setPaidBy(payerId);
        expense.setCreatedBy(1);
        expense.setDescription("Test expense");
        expense.setAmount(new BigDecimal(amount));
        return expense;
    }

    private void mockExpenseSave() {
        when(expenseRepository.save(any(Expense.class))).thenAnswer(invocation -> {
            Expense expense = invocation.getArgument(0);
            expense.setExpenseId(33);
            return expense;
        });
    }
}
