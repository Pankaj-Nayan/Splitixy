package com.splitixy.service;

import com.splitixy.entity.Expense;
import com.splitixy.entity.ExpenseSplit;
import com.splitixy.entity.GroupDeparture;
import com.splitixy.entity.GroupMember;
import com.splitixy.entity.GroupMemberId;
import com.splitixy.entity.PaymentSettlement;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.ExpenseRepository;
import com.splitixy.repository.ExpenseSplitRepository;
import com.splitixy.repository.GroupDepartureRepository;
import com.splitixy.repository.GroupMemberRepository;
import com.splitixy.repository.PaymentSettlementRepository;
import com.splitixy.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Balances and expense changes once a member has left through the leave action. */
class FormerMemberBalanceTest {

    private static final int GROUP = 5;
    private static final int ASHA = 1;
    private static final int RAVI = 2;
    private static final int MEERA = 3;

    private GroupDepartureRepository departures;
    private ExpenseRepository expenseRepository;
    private ExpenseSplitRepository splits;
    private GroupMemberRepository members;
    private BalanceService balanceService;
    private ExpenseService expenseService;

    @BeforeEach
    void setUp() {
        expenseRepository = mock(ExpenseRepository.class);
        splits = mock(ExpenseSplitRepository.class);
        members = mock(GroupMemberRepository.class);
        departures = mock(GroupDepartureRepository.class);
        PaymentSettlementRepository settlements = mock(PaymentSettlementRepository.class);
        ExpenseGroupRepository groups = mock(ExpenseGroupRepository.class);

        // Meera left; Asha and Ravi remain.
        when(members.findByIdGroupId(GROUP)).thenReturn(List.of(member(ASHA), member(RAVI)));
        when(members.existsById(any(GroupMemberId.class))).thenAnswer(call -> {
            GroupMemberId id = call.getArgument(0);
            return id.getUserId() != MEERA;
        });
        // Meera's dinner share (300) was settled with a 300 payment to Asha before she left.
        Expense dinner = expense(10, ASHA, "900.00");
        when(expenseRepository.findByGroupIdOrderByExpenseDateDescExpenseIdDesc(GROUP)).thenReturn(List.of(dinner));
        when(expenseRepository.findById(10)).thenReturn(java.util.Optional.of(dinner));
        when(splits.findByExpenseId(10)).thenReturn(List.of(split(10, ASHA, "300.00"), split(10, RAVI, "300.00"),
                split(10, MEERA, "300.00")));
        PaymentSettlement payment = new PaymentSettlement();
        payment.setPayerId(MEERA);
        payment.setReceiverId(ASHA);
        payment.setAmount(new BigDecimal("300.00"));
        when(settlements.findByGroupIdAndStatusOrderBySettledAtDesc(GROUP, "SUCCESS")).thenReturn(List.of(payment));

        expenseService = new ExpenseService(expenseRepository, splits, members, groups, mock(UserService.class));
        expenseService.setGroupDepartureRepository(departures);
        balanceService = new BalanceService(expenseService, splits, members, mock(UserRepository.class), groups,
                settlements);
        balanceService.setGroupDepartureRepository(departures);
        com.splitixy.entity.ExpenseGroup group = new com.splitixy.entity.ExpenseGroup();
        group.setGroupId(GROUP);
        group.setCreatedBy(ASHA);
        when(groups.findById(GROUP)).thenReturn(java.util.Optional.of(group));
    }

    @Test
    void aRecordedFormerMemberKeepsTheGroupBalanced() {
        when(departures.findByGroupId(GROUP)).thenReturn(List.of(new GroupDeparture(GROUP, MEERA, LocalDateTime.now())));

        Map<Integer, BigDecimal> result = balanceService.calculateBalances(GROUP);

        assertEquals(new BigDecimal("300.00"), result.get(ASHA));
        assertEquals(new BigDecimal("-300.00"), result.get(RAVI));
        assertFalse(result.containsKey(MEERA), "settled former members are not listed");
        assertEquals(1, balanceService.calculateDebts(GROUP).size());
    }

    @Test
    void aMemberRemovedWithoutLeavingStillMarksTheDataIncomplete() {
        when(departures.findByGroupId(GROUP)).thenReturn(List.of());

        assertThrows(BalanceService.IncompleteExpenseDataException.class, () -> balanceService.calculateBalances(GROUP));
    }

    @Test
    void expensesInvolvingAFormerMemberCannotBeChangedOrDeleted() {
        when(departures.findByGroupId(GROUP)).thenReturn(List.of(new GroupDeparture(GROUP, MEERA, LocalDateTime.now())));

        assertTrue(expenseService.involvesFormerMember(expenseRepository.findById(10).orElseThrow()));
        assertThrows(ExpenseService.ExpenseLockedException.class, () -> expenseService.deleteExpense(10, ASHA));
        Expense change = expense(10, ASHA, "600.00");
        assertThrows(ExpenseService.ExpenseLockedException.class,
                () -> expenseService.updateExpense(10, ASHA, change, "EQUAL", Map.of()));
        verify(splits, never()).deleteByExpenseId(anyInt());
        verify(expenseRepository, never()).delete(any(Expense.class));
    }

    @Test
    void lockedExpenseIdsPicksOutOnlyExpensesInvolvingAFormerMember() {
        when(departures.findByGroupId(GROUP)).thenReturn(List.of(new GroupDeparture(GROUP, MEERA, LocalDateTime.now())));
        Expense dinner = expenseRepository.findById(10).orElseThrow();
        Expense coffee = expense(11, ASHA, "200.00");
        when(expenseRepository.findAllById(any())).thenReturn(List.of(dinner, coffee));
        when(splits.findByExpenseIdIn(any())).thenReturn(List.of(split(10, MEERA, "300.00"), split(10, ASHA, "300.00"),
                split(11, ASHA, "100.00"), split(11, RAVI, "100.00")));

        assertEquals(java.util.Set.of(10), expenseService.lockedExpenseIds(List.of(10, 11)));
    }

    @Test
    void nothingIsLockedWhenNobodyHasLeft() {
        when(departures.findByGroupId(GROUP)).thenReturn(List.of());
        Expense dinner = expenseRepository.findById(10).orElseThrow();
        when(expenseRepository.findAllById(any())).thenReturn(List.of(dinner));

        assertTrue(expenseService.lockedExpenseIds(List.of(10)).isEmpty());
    }

    private static Expense expense(int id, int payer, String amount) {
        Expense expense = new Expense();
        expense.setExpenseId(id);
        expense.setGroupId(GROUP);
        expense.setPaidBy(payer);
        expense.setCreatedBy(ASHA);
        expense.setAmount(new BigDecimal(amount));
        expense.setDescription("Dinner");
        expense.setExpenseDate(LocalDateTime.of(2026, 12, 1, 0, 0));
        return expense;
    }

    private static ExpenseSplit split(int expenseId, int userId, String amount) {
        ExpenseSplit split = new ExpenseSplit();
        split.setExpenseId(expenseId);
        split.setUserId(userId);
        split.setAmountOwed(new BigDecimal(amount));
        return split;
    }

    private static GroupMember member(int userId) {
        GroupMember member = new GroupMember();
        member.setId(new GroupMemberId(GROUP, userId));
        return member;
    }
}
