package com.splitixy.service;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.GroupDeparture;
import com.splitixy.entity.GroupMemberId;
import com.splitixy.entity.RecurringExpense;
import com.splitixy.entity.RecurringExpenseShare;
import com.splitixy.entity.Trip;
import com.splitixy.entity.TripParticipant;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.GroupDepartureRepository;
import com.splitixy.repository.GroupMemberRepository;
import com.splitixy.repository.RecurringExpenseRepository;
import com.splitixy.repository.TripRepository;
import com.splitixy.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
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

class GroupLeaveServiceTest {

    private static final int GROUP = 5;
    private static final int CREATOR = 1;
    private static final int RAVI = 2;
    private static final int MEERA = 3;

    private GroupMemberRepository members;
    private GroupDepartureRepository departures;
    private BalanceService balances;
    private TripRepository trips;
    private RecurringExpenseRepository schedules;
    private GroupLeaveService service;

    @BeforeEach
    void setUp() {
        ExpenseGroupRepository groups = mock(ExpenseGroupRepository.class);
        members = mock(GroupMemberRepository.class);
        departures = mock(GroupDepartureRepository.class);
        balances = mock(BalanceService.class);
        trips = mock(TripRepository.class);
        schedules = mock(RecurringExpenseRepository.class);
        service = new GroupLeaveService(groups, members, departures, balances, trips, schedules,
                mock(UserRepository.class));

        ExpenseGroup group = new ExpenseGroup();
        group.setGroupId(GROUP);
        group.setGroupName("Goa trip");
        group.setCreatedBy(CREATOR);
        when(groups.findById(GROUP)).thenReturn(Optional.of(group));
        when(groups.findByIdForUpdate(GROUP)).thenReturn(Optional.of(group));
        for (int id : List.of(CREATOR, RAVI, MEERA)) {
            when(members.existsById(new GroupMemberId(GROUP, id))).thenReturn(true);
        }
        when(departures.findByGroupIdAndUserId(any(), any())).thenReturn(Optional.empty());
        when(trips.findByGroup_GroupIdOrderByStartDateDescTripIdDesc(GROUP)).thenReturn(List.of());
        when(schedules.findByGroupIdInOrderByNextOccurrenceDateAscRecurringExpenseIdAsc(List.of(GROUP)))
                .thenReturn(List.of());
    }

    @Test
    void theCreatorAndOutsidersCannotLeave() {
        settled();
        assertFalse(service.check(GROUP, CREATOR).allowed());
        assertTrue(service.check(GROUP, CREATOR).reason().contains("created this group"));
        assertFalse(service.check(GROUP, 99).allowed());
        assertThrows(IllegalArgumentException.class, () -> service.leave(GROUP, CREATOR));
        verify(members, never()).deleteById(any());
    }

    @Test
    void membersMustBeSettledUpFirst() {
        when(balances.calculateBalances(GROUP)).thenReturn(Map.of(
                CREATOR, new BigDecimal("250.00"), RAVI, new BigDecimal("-250.00"), MEERA, new BigDecimal("0.00")));

        GroupLeaveService.LeaveCheck owes = service.check(GROUP, RAVI);
        GroupLeaveService.LeaveCheck settled = service.check(GROUP, MEERA);

        assertFalse(owes.allowed());
        assertEquals("You still owe ₹250.00 in this group. Settle up before leaving.", owes.reason());
        assertTrue(settled.allowed());
        assertThrows(IllegalArgumentException.class, () -> service.leave(GROUP, RAVI));
        verify(members, never()).deleteById(any());
    }

    @Test
    void membersWhoAreOwedMustBePaidFirst() {
        when(balances.calculateBalances(GROUP)).thenReturn(Map.of(
                CREATOR, new BigDecimal("-1200.50"), RAVI, new BigDecimal("1200.50")));

        assertEquals("You're still owed ₹1,200.50 in this group. Get settled up before leaving.",
                service.check(GROUP, RAVI).reason());
    }

    @Test
    void leavingIsRefusedWhileBalancesCannotBeWorkedOut() {
        when(balances.calculateBalances(GROUP)).thenThrow(
                new BalanceService.IncompleteExpenseDataException("Member shares have not been recorded."));

        assertFalse(service.check(GROUP, RAVI).allowed());
        assertThrows(IllegalArgumentException.class, () -> service.leave(GROUP, RAVI));
    }

    @Test
    void leavingRemovesMembershipRecordsTheDepartureAndCleansUp() {
        settled();
        ExpenseGroup group = new ExpenseGroup();
        group.setGroupId(GROUP);
        Trip trip = new Trip();
        trip.setGroup(group);
        trip.getParticipants().add(new TripParticipant(trip, RAVI));
        trip.getParticipants().add(new TripParticipant(trip, MEERA));
        when(trips.findByGroup_GroupIdOrderByStartDateDescTripIdDesc(GROUP)).thenReturn(List.of(trip));
        RecurringExpense ravisShare = schedule(CREATOR, List.of(CREATOR, RAVI));
        RecurringExpense ravisBill = schedule(RAVI, List.of(CREATOR, MEERA));
        RecurringExpense notRavi = schedule(CREATOR, List.of(CREATOR, MEERA));
        when(schedules.findByGroupIdInOrderByNextOccurrenceDateAscRecurringExpenseIdAsc(List.of(GROUP)))
                .thenReturn(List.of(ravisShare, ravisBill, notRavi));

        GroupLeaveService.Result result = service.leave(GROUP, RAVI);

        verify(members).deleteById(new GroupMemberId(GROUP, RAVI));
        ArgumentCaptor<GroupDeparture> departure = ArgumentCaptor.forClass(GroupDeparture.class);
        verify(departures).save(departure.capture());
        assertEquals(RAVI, departure.getValue().getUserId());
        assertEquals(GROUP, departure.getValue().getGroupId());
        assertEquals(List.of(MEERA), trip.getParticipants().stream().map(TripParticipant::getUserId).toList());
        assertEquals(RecurringExpense.Status.PAUSED, ravisShare.getStatus());
        assertTrue(ravisShare.isPausedBySystem());
        assertEquals(RecurringExpense.Status.PAUSED, ravisBill.getStatus());
        assertEquals(RecurringExpense.Status.ACTIVE, notRavi.getStatus());
        assertEquals(new GroupLeaveService.Result("Goa trip", 1, 2), result);
    }

    private void settled() {
        when(balances.calculateBalances(GROUP)).thenReturn(Map.of(
                CREATOR, new BigDecimal("0.00"), RAVI, new BigDecimal("0.00"), MEERA, new BigDecimal("0.00")));
    }

    private RecurringExpense schedule(int payer, List<Integer> participants) {
        RecurringExpense schedule = new RecurringExpense();
        schedule.setGroupId(GROUP);
        schedule.setPaidBy(payer);
        participants.forEach(id -> schedule.getShares().add(new RecurringExpenseShare(id, null)));
        schedule.setStatus(RecurringExpense.Status.ACTIVE);
        return schedule;
    }
}
