package com.splitixy.service;

import com.splitixy.entity.Expense;
import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.GroupMember;
import com.splitixy.entity.GroupMemberId;
import com.splitixy.entity.RecurringExpense;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.ExpenseRepository;
import com.splitixy.repository.GroupMemberRepository;
import com.splitixy.repository.RecurringExpenseOccurrenceRepository;
import com.splitixy.repository.RecurringExpenseRepository;
import com.splitixy.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RecurringExpenseServiceTest {

    private static final int GROUP = 5;
    private static final int GROUP_CREATOR = 1;
    private static final int SCHEDULE_CREATOR = 2;
    private static final int MEMBER = 3;
    private static final int OUTSIDER = 99;
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 15);

    private RecurringExpenseRepository schedules;
    private RecurringExpenseOccurrenceRepository occurrences;
    private ExpenseRepository expenses;
    private GroupMemberRepository members;
    private RecurringExpenseService service;
    private final List<GroupMember> groupMembers = new ArrayList<>();

    @BeforeEach
    void setUp() {
        schedules = mock(RecurringExpenseRepository.class);
        occurrences = mock(RecurringExpenseOccurrenceRepository.class);
        expenses = mock(ExpenseRepository.class);
        members = mock(GroupMemberRepository.class);
        ExpenseGroupRepository groups = mock(ExpenseGroupRepository.class);
        service = new RecurringExpenseService(schedules, occurrences, expenses, members, groups,
                mock(UserRepository.class));

        ExpenseGroup group = new ExpenseGroup();
        group.setGroupId(GROUP);
        group.setCreatedBy(GROUP_CREATOR);
        when(groups.findById(GROUP)).thenReturn(Optional.of(group));
        for (int id : List.of(GROUP_CREATOR, SCHEDULE_CREATOR, MEMBER)) {
            GroupMember member = new GroupMember();
            member.setId(new GroupMemberId(GROUP, id));
            groupMembers.add(member);
        }
        when(members.findByIdGroupId(GROUP)).thenAnswer(call -> List.copyOf(groupMembers));
        when(members.existsById(any(GroupMemberId.class))).thenAnswer(call ->
                groupMembers.stream().anyMatch(m -> m.getId().equals(call.getArgument(0))));
        when(schedules.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void createsAScheduleStartingOnTheFirstDate() {
        RecurringExpense schedule = service.create(SCHEDULE_CREATOR, input("EQUAL", Map.of(), LocalDate.of(2026, 12, 31)), TODAY);

        assertEquals(RecurringExpense.Status.ACTIVE, schedule.getStatus());
        assertEquals(LocalDate.of(2026, 12, 31), schedule.getNextOccurrenceDate());
        assertEquals(LocalDate.of(2026, 12, 31), schedule.getAnchorDate());
        assertEquals(2, schedule.getShares().size());
        assertEquals(new BigDecimal("1500.00"), schedule.getAmount());
    }

    @Test
    void rejectsPastStartsBadSharesAndOutsiders() {
        assertThrows(IllegalArgumentException.class,
                () -> service.create(SCHEDULE_CREATOR, input("EQUAL", Map.of(), TODAY.minusDays(1)), TODAY));
        assertThrows(IllegalArgumentException.class, () -> service.create(SCHEDULE_CREATOR,
                input("CUSTOM", Map.of(SCHEDULE_CREATOR, new BigDecimal("1000"), MEMBER, new BigDecimal("400")), TODAY), TODAY));
        assertThrows(TripService.TripAccessException.class,
                () -> service.create(OUTSIDER, input("EQUAL", Map.of(), TODAY), TODAY));
        verify(schedules, never()).save(any());

        RecurringExpense custom = service.create(SCHEDULE_CREATOR,
                input("CUSTOM", Map.of(SCHEDULE_CREATOR, new BigDecimal("1000"), MEMBER, new BigDecimal("500")), TODAY), TODAY);
        assertEquals(new BigDecimal("1000.00"), custom.getShares().getFirst().getAmount());
    }

    @Test
    void membersViewButOnlyTheCreatorsManage() {
        RecurringExpense schedule = stored();

        assertEquals(schedule, service.getForMember(7, MEMBER));
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(TripService.TripAccessException.class,
                () -> service.getForMember(7, OUTSIDER)).getStatus());
        assertTrue(service.canManage(schedule, SCHEDULE_CREATOR));
        assertTrue(service.canManage(schedule, GROUP_CREATOR));
        assertFalse(service.canManage(schedule, MEMBER));

        assertThrows(TripService.TripAccessException.class, () -> service.pause(7, MEMBER));
        assertThrows(TripService.TripAccessException.class, () -> service.cancel(7, MEMBER));
        assertThrows(TripService.TripAccessException.class, () -> service.delete(7, MEMBER));
        assertThrows(TripService.TripAccessException.class,
                () -> service.update(7, MEMBER, input("EQUAL", Map.of(), TODAY), TODAY));
        assertEquals(RecurringExpense.Status.ACTIVE, schedule.getStatus());

        service.pause(7, GROUP_CREATOR);
        assertEquals(RecurringExpense.Status.PAUSED, schedule.getStatus());
    }

    @Test
    void resumingDoesNotBackfillMissedDates() {
        RecurringExpense schedule = stored();
        schedule.setStatus(RecurringExpense.Status.PAUSED);
        schedule.setNextIndex(1);
        schedule.setNextOccurrenceDate(LocalDate.of(2026, 9, 1));

        service.resume(7, SCHEDULE_CREATOR, TODAY);

        assertEquals(RecurringExpense.Status.ACTIVE, schedule.getStatus());
        assertEquals(LocalDate.of(2027, 1, 1), schedule.getNextOccurrenceDate());
    }

    @Test
    void resumingIsRefusedWhileAParticipantIsMissing() {
        RecurringExpense schedule = stored();
        schedule.setStatus(RecurringExpense.Status.PAUSED);
        groupMembers.removeIf(member -> member.getId().getUserId() == MEMBER);

        assertThrows(IllegalArgumentException.class, () -> service.resume(7, SCHEDULE_CREATOR, TODAY));
        assertEquals(RecurringExpense.Status.PAUSED, schedule.getStatus());
    }

    @Test
    void editsApplyFromTheNextOccurrenceOnly() {
        RecurringExpense schedule = stored();
        schedule.setLastGeneratedDate(LocalDate.of(2026, 12, 1));

        // Amount change only: the rule and the next date stay.
        RecurringExpenseService.Input cheaper = new RecurringExpenseService.Input(GROUP, "Flat rent",
                new BigDecimal("1200"), "Utilities", SCHEDULE_CREATOR, "EQUAL", List.of(SCHEDULE_CREATOR, MEMBER),
                Map.of(), RecurringExpense.Frequency.MONTHLY, 1, LocalDate.of(2026, 9, 1), null);
        service.update(7, SCHEDULE_CREATOR, cheaper, TODAY);
        assertEquals(new BigDecimal("1200.00"), schedule.getAmount());
        assertEquals(LocalDate.of(2027, 1, 1), schedule.getNextOccurrenceDate());
        verify(expenses, never()).save(any(Expense.class));

        // Changing the rule needs a first date from today, and re-anchors on it.
        RecurringExpenseService.Input weekly = new RecurringExpenseService.Input(GROUP, "Flat rent",
                new BigDecimal("1200"), "Utilities", SCHEDULE_CREATOR, "EQUAL", List.of(SCHEDULE_CREATOR, MEMBER),
                Map.of(), RecurringExpense.Frequency.WEEKLY, 1, LocalDate.of(2026, 9, 1), null);
        assertThrows(IllegalArgumentException.class, () -> service.update(7, SCHEDULE_CREATOR, weekly, TODAY));
        RecurringExpenseService.Input weeklyFromFriday = new RecurringExpenseService.Input(GROUP, "Flat rent",
                new BigDecimal("1200"), "Utilities", SCHEDULE_CREATOR, "EQUAL", List.of(SCHEDULE_CREATOR, MEMBER),
                Map.of(), RecurringExpense.Frequency.WEEKLY, 1, LocalDate.of(2026, 12, 18), null);
        service.update(7, SCHEDULE_CREATOR, weeklyFromFriday, TODAY);
        assertEquals(LocalDate.of(2026, 12, 18), schedule.getNextOccurrenceDate());
        assertEquals(LocalDate.of(2026, 12, 18), schedule.getAnchorDate());
    }

    @Test
    void deletingAScheduleKeepsItsExpenses() {
        RecurringExpense schedule = stored();

        service.delete(7, SCHEDULE_CREATOR);

        verify(expenses).unlinkRecurring(7);
        verify(occurrences).deleteBySchedule(7);
        verify(schedules).delete(schedule);
        verify(expenses, never()).delete(any(Expense.class));
        verify(expenses, never()).deleteAll();
    }

    @Test
    void cancellingStopsFutureOccurrences() {
        RecurringExpense schedule = stored();

        service.cancel(7, SCHEDULE_CREATOR);

        assertEquals(RecurringExpense.Status.CANCELLED, schedule.getStatus());
        assertEquals(null, schedule.getNextOccurrenceDate());
        assertThrows(IllegalArgumentException.class,
                () -> service.update(7, SCHEDULE_CREATOR, input("EQUAL", Map.of(), TODAY), TODAY));
    }

    private RecurringExpense stored() {
        RecurringExpense schedule = new RecurringExpense();
        schedule.setRecurringExpenseId(7);
        schedule.setGroupId(GROUP);
        schedule.setDescription("Flat rent");
        schedule.setAmount(new BigDecimal("1500.00"));
        schedule.setPaidBy(SCHEDULE_CREATOR);
        schedule.setSplitType("EQUAL");
        schedule.getShares().add(new com.splitixy.entity.RecurringExpenseShare(SCHEDULE_CREATOR, null));
        schedule.getShares().add(new com.splitixy.entity.RecurringExpenseShare(MEMBER, null));
        schedule.setFrequency(RecurringExpense.Frequency.MONTHLY);
        schedule.setIntervalCount(1);
        schedule.setStartDate(LocalDate.of(2026, 9, 1));
        schedule.setAnchorDate(LocalDate.of(2026, 9, 1));
        schedule.setNextIndex(4);
        schedule.setNextOccurrenceDate(LocalDate.of(2027, 1, 1));
        schedule.setStatus(RecurringExpense.Status.ACTIVE);
        schedule.setCreatedBy(SCHEDULE_CREATOR);
        when(schedules.findById(7)).thenReturn(Optional.of(schedule));
        return schedule;
    }

    private RecurringExpenseService.Input input(String split, Map<Integer, BigDecimal> shares, LocalDate start) {
        return new RecurringExpenseService.Input(GROUP, " Flat rent ", new BigDecimal("1500"), "Utilities",
                SCHEDULE_CREATOR, split, List.of(SCHEDULE_CREATOR, MEMBER), shares,
                RecurringExpense.Frequency.MONTHLY, 1, start, null);
    }
}
