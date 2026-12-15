package com.splitixy.service;

import com.splitixy.entity.Expense;
import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.GroupMember;
import com.splitixy.entity.GroupMemberId;
import com.splitixy.entity.Trip;
import com.splitixy.entity.TripParticipant;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.ExpenseRepository;
import com.splitixy.repository.ExpenseSplitRepository;
import com.splitixy.repository.GroupMemberRepository;
import com.splitixy.repository.TripRepository;
import com.splitixy.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TripServiceTest {

    private static final int GROUP = 10;
    private static final int CREATOR = 1;
    private static final int PARTICIPANT = 2;
    private static final int MEMBER = 3;
    private static final int OUTSIDER = 99;

    private TripRepository trips;
    private ExpenseGroupRepository groups;
    private GroupMemberRepository members;
    private ExpenseRepository expenses;
    private TripService service;
    private ExpenseGroup group;

    @BeforeEach
    void setUp() {
        trips = mock(TripRepository.class);
        groups = mock(ExpenseGroupRepository.class);
        members = mock(GroupMemberRepository.class);
        expenses = mock(ExpenseRepository.class);
        service = new TripService(trips, groups, members, expenses, mock(ExpenseSplitRepository.class),
                mock(UserRepository.class), mock(BalanceService.class));
        group = new ExpenseGroup();
        group.setGroupId(GROUP);
        group.setGroupName("Goa");
        when(groups.findById(GROUP)).thenReturn(Optional.of(group));
        List<GroupMember> groupMembers = new ArrayList<>();
        for (int id : List.of(CREATOR, PARTICIPANT, MEMBER)) {
            GroupMember member = new GroupMember();
            member.setId(new GroupMemberId(GROUP, id));
            groupMembers.add(member);
            when(members.existsById(new GroupMemberId(GROUP, id))).thenReturn(true);
        }
        when(members.findByIdGroupId(GROUP)).thenReturn(groupMembers);
        when(trips.save(any(Trip.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void createsTripWithParticipantsAndCategories() {
        Trip trip = service.create(CREATOR, input(List.of(CREATOR, PARTICIPANT), new BigDecimal("10000"),
                List.of(new TripService.CategoryInput("Food & Dining", new BigDecimal("4000")),
                        new TripService.CategoryInput("", null))));

        assertEquals("Coorg weekend", trip.getName());
        assertEquals(CREATOR, trip.getCreatedBy());
        assertEquals(2, trip.getParticipants().size());
        assertEquals(1, trip.getCategories().size());
        assertEquals(new BigDecimal("4000.00"), trip.getCategories().getFirst().getAllocatedAmount());
    }

    @Test
    void outsidersCannotCreateTripsInAGroup() {
        TripService.TripAccessException error = assertThrows(TripService.TripAccessException.class,
                () -> service.create(OUTSIDER, input(List.of(CREATOR), null, List.of())));
        assertEquals(HttpStatus.FORBIDDEN, error.getStatus());
        verify(trips, never()).save(any());
    }

    @Test
    void rejectsInvalidPlans() {
        assertThrows(IllegalArgumentException.class, () -> service.create(CREATOR,
                input(List.of(CREATOR, OUTSIDER), null, List.of())));
        assertThrows(IllegalArgumentException.class, () -> service.create(CREATOR,
                input(List.of(), null, List.of())));
        assertThrows(IllegalArgumentException.class, () -> service.create(CREATOR,
                new TripService.TripInput(GROUP, "Trip", "Goa", LocalDate.of(2027, 1, 5),
                        LocalDate.of(2027, 1, 4), null, null, List.of(CREATOR), List.of())));
        assertThrows(IllegalArgumentException.class, () -> service.create(CREATOR,
                input(List.of(CREATOR), new BigDecimal("1000"),
                        List.of(new TripService.CategoryInput("Travel", new BigDecimal("1200"))))));
        assertThrows(IllegalArgumentException.class, () -> service.create(CREATOR,
                input(List.of(CREATOR), null,
                        List.of(new TripService.CategoryInput("Travel", BigDecimal.ONE),
                                new TripService.CategoryInput("travel", BigDecimal.TEN)))));
    }

    @Test
    void groupMembersCanViewButOutsidersCannot() {
        Trip trip = storedTrip();

        assertEquals(trip, service.getForMember(trip.getTripId(), MEMBER));
        TripService.TripAccessException error = assertThrows(TripService.TripAccessException.class,
                () -> service.getForMember(trip.getTripId(), OUTSIDER));
        assertEquals(HttpStatus.FORBIDDEN, error.getStatus());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(TripService.TripAccessException.class,
                () -> service.getForMember(12345, CREATOR)).getStatus());
    }

    @Test
    void onlyParticipantsOrTheCreatorCanEdit() {
        Trip trip = storedTrip();

        assertTrue(service.canEdit(trip, CREATOR));
        assertTrue(service.canEdit(trip, PARTICIPANT));
        assertFalse(service.canEdit(trip, MEMBER));

        TripService.TripInput change = input(List.of(PARTICIPANT, MEMBER), null, List.of());
        assertThrows(TripService.TripAccessException.class, () -> service.update(trip.getTripId(), MEMBER, change));
        assertThrows(TripService.TripAccessException.class, () -> service.update(trip.getTripId(), OUTSIDER, change));

        Trip updated = service.update(trip.getTripId(), PARTICIPANT, change);
        assertEquals(Set.of(PARTICIPANT, MEMBER), Set.copyOf(updated.getParticipants().stream()
                .map(TripParticipant::getUserId).toList()));
    }

    @Test
    void addingExpensesToATripNeedsEditRightsAndTheSameGroup() {
        Trip trip = storedTrip();

        assertEquals(trip, service.requireTripInGroup(trip.getTripId(), GROUP, PARTICIPANT));
        assertThrows(TripService.TripAccessException.class,
                () -> service.requireTripInGroup(trip.getTripId(), GROUP, MEMBER));
        assertThrows(IllegalArgumentException.class,
                () -> service.requireTripInGroup(trip.getTripId(), 11, PARTICIPANT));
    }

    @Test
    void onlyTheCreatorCanDeleteAndExpensesAreKept() {
        Trip trip = storedTrip();

        assertThrows(TripService.TripAccessException.class, () -> service.delete(trip.getTripId(), PARTICIPANT));
        verify(trips, never()).delete(any());

        service.delete(trip.getTripId(), CREATOR);
        verify(expenses).unlinkTrip(trip.getTripId());
        verify(trips).delete(trip);
        verify(expenses, never()).delete(any(Expense.class));
    }

    @Test
    void statusFollowsTheDates() {
        Trip trip = storedTrip();
        assertEquals(Trip.Status.PLANNED, trip.statusOn(LocalDate.of(2027, 1, 9)));
        assertEquals(Trip.Status.ONGOING, trip.statusOn(LocalDate.of(2027, 1, 10)));
        assertEquals(Trip.Status.ONGOING, trip.statusOn(LocalDate.of(2027, 1, 12)));
        assertEquals(Trip.Status.COMPLETED, trip.statusOn(LocalDate.of(2027, 1, 13)));
        assertEquals(3, trip.getDays());
    }

    private Trip storedTrip() {
        Trip trip = new Trip();
        trip.setTripId(7);
        trip.setGroup(group);
        trip.setName("Coorg weekend");
        trip.setDestination("Coorg");
        trip.setStartDate(LocalDate.of(2027, 1, 10));
        trip.setEndDate(LocalDate.of(2027, 1, 12));
        trip.setCreatedBy(CREATOR);
        trip.getParticipants().add(new TripParticipant(trip, PARTICIPANT));
        when(trips.findById(7)).thenReturn(Optional.of(trip));
        return trip;
    }

    private TripService.TripInput input(List<Integer> participants, BigDecimal budget,
                                        List<TripService.CategoryInput> categories) {
        return new TripService.TripInput(GROUP, " Coorg weekend ", "Coorg", LocalDate.of(2027, 1, 10),
                LocalDate.of(2027, 1, 12), budget, null, participants, categories);
    }
}
