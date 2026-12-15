package com.splitixy.service;

import com.splitixy.entity.Expense;
import com.splitixy.entity.GroupMember;
import com.splitixy.entity.GroupMemberId;
import com.splitixy.repository.ExpenseRepository;
import com.splitixy.repository.GroupMemberRepository;
import com.splitixy.repository.TripRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TripEstimateServiceTest {

    private static final int GROUP = 4;

    private ExpenseRepository expenses;
    private TripEstimateService service;

    @BeforeEach
    void setUp() {
        expenses = mock(ExpenseRepository.class);
        GroupMemberRepository members = mock(GroupMemberRepository.class);
        TripRepository trips = mock(TripRepository.class);
        service = new TripEstimateService(expenses, members, trips);
        List<GroupMember> groupMembers = new ArrayList<>();
        for (int id = 1; id <= 4; id++) {
            GroupMember member = new GroupMember();
            member.setId(new GroupMemberId(GROUP, id));
            groupMembers.add(member);
            when(members.existsById(new GroupMemberId(GROUP, id))).thenReturn(true);
        }
        when(members.findByIdGroupId(GROUP)).thenReturn(groupMembers);
        when(trips.findByGroup_GroupIdOrderByStartDateDescTripIdDesc(GROUP)).thenReturn(List.of());
    }

    @Test
    void refusesToEstimateFromTooLittleHistory() {
        when(expenses.findByGroupIdOrderByExpenseDateDescExpenseIdDesc(GROUP)).thenReturn(List.of(
                expense("100", 1, "Food & Dining"), expense("100", 1, "Food & Dining"),
                expense("100", 2, "Travel"), expense("100", 2, "Travel"), expense("100", 2, "Travel")));

        TripEstimateService.Estimate estimate = service.estimate(GROUP, 1,
                LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 3), 2);

        assertFalse(estimate.sufficientHistory());
        assertTrue(estimate.insufficientReason().startsWith("Not enough history"));
        assertNull(estimate.estimatedTotal());
        assertNull(estimate.averagePerDay());
    }

    @Test
    void scalesTheGroupDailyAverageByTripLengthAndParticipants() {
        // 1,000 over a 10-day span (1st to 10th) on 3 distinct days -> 100.00 per day.
        when(expenses.findByGroupIdOrderByExpenseDateDescExpenseIdDesc(GROUP)).thenReturn(List.of(
                expense("300", 1, "Food & Dining"), expense("200", 1, "Travel"),
                expense("100", 5, "Food & Dining"), expense("150", 10, "Accommodation"),
                expense("250", 10, "Food & Dining")));

        TripEstimateService.Estimate estimate = service.estimate(GROUP, 1,
                LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 3), 2);

        assertTrue(estimate.sufficientHistory());
        assertEquals(10L, estimate.historyDays());
        assertEquals(new BigDecimal("100.00"), estimate.averagePerDay());
        assertEquals(new BigDecimal("25.00"), estimate.averagePerParticipantPerDay());
        // 100.00 x 3 days x 2/4 members
        assertEquals(new BigDecimal("150.00"), estimate.estimatedTotal());
        assertEquals("₹100.00 per day × 3 days × 2/4 participants = ₹150.00", estimate.formula());
        assertEquals("Food & Dining", estimate.categories().getFirst().category());
        assertEquals(new BigDecimal("65.00"), estimate.categories().getFirst().perDay());
        assertEquals(2, estimate.travelSpending().expenseCount());
        assertEquals(new BigDecimal("350.00"), estimate.travelSpending().total());
    }

    @Test
    void withoutDatesItShowsAveragesButNoTotal() {
        when(expenses.findByGroupIdOrderByExpenseDateDescExpenseIdDesc(GROUP)).thenReturn(List.of(
                expense("300", 1, null), expense("200", 1, null), expense("100", 5, null),
                expense("150", 10, null), expense("250", 10, null)));

        TripEstimateService.Estimate estimate = service.estimate(GROUP, 1, null, null, 0);

        assertTrue(estimate.sufficientHistory());
        assertNull(estimate.estimatedTotal());
        assertNull(estimate.formula());
        assertEquals(4, estimate.participants());
    }

    @Test
    void nonMembersGetNoEstimate() {
        assertThrows(TripService.TripAccessException.class,
                () -> service.estimate(GROUP, 99, null, null, 0));
    }

    private Expense expense(String amount, int day, String category) {
        Expense expense = new Expense();
        expense.setGroupId(GROUP);
        expense.setAmount(new BigDecimal(amount));
        expense.setCategory(category);
        expense.setExpenseDate(LocalDate.of(2026, 11, day).atStartOfDay());
        return expense;
    }
}
