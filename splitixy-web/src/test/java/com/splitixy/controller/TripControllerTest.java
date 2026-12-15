package com.splitixy.controller;

import com.splitixy.entity.Expense;
import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.Trip;
import com.splitixy.entity.User;
import com.splitixy.service.ExpenseGroupService;
import com.splitixy.service.ExpenseService;
import com.splitixy.service.GroupMemberService;
import com.splitixy.service.TripEstimateService;
import com.splitixy.service.TripService;
import com.splitixy.service.UserService;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.ui.ExtendedModelMap;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TripControllerTest {

    private final TripService tripService = mock(TripService.class);
    private final TripEstimateService estimateService = mock(TripEstimateService.class);
    private final ExpenseGroupService groupService = mock(ExpenseGroupService.class);
    private final TripController controller = new TripController(tripService, estimateService, groupService);

    @Test
    void signedOutVisitorsAreSentToLogin() {
        HttpSession session = session(null);
        assertEquals("redirect:/login", controller.trips(session, new ExtendedModelMap()));
        assertEquals("redirect:/login", controller.newTrip(null, session, new ExtendedModelMap()));
        assertEquals("redirect:/login", controller.trip(1, session, new ExtendedModelMap()));
        assertEquals("redirect:/login", controller.deleteTrip(1, session));
        assertEquals(401, controller.estimate(1, null, null, 0, session).getStatusCode().value());
        verifyNoInteractions(tripService, estimateService);
    }

    @Test
    void tripsOutsideYourGroupsAreNotShown() {
        when(tripService.detail(5, 3)).thenThrow(
                new TripService.TripAccessException(HttpStatus.FORBIDDEN, "no"));
        assertEquals("redirect:/trips?error=unavailable", controller.trip(5, session(3), new ExtendedModelMap()));
    }

    @Test
    void membersWhoAreNotParticipantsCannotOpenTheEditForm() {
        Trip trip = new Trip();
        trip.setTripId(5);
        when(tripService.getForMember(5, 3)).thenReturn(trip);
        when(tripService.canEdit(trip, 3)).thenReturn(false);

        assertEquals("redirect:/trips/5?error=forbidden", controller.editTrip(5, session(3), new ExtendedModelMap()));
    }

    @Test
    void forbiddenEditsAndDeletesRedirectWithoutChanges() {
        when(tripService.update(eq(5), eq(3), any())).thenThrow(
                new TripService.TripAccessException(HttpStatus.FORBIDDEN, "no"));
        org.mockito.Mockito.doThrow(new TripService.TripAccessException(HttpStatus.FORBIDDEN, "no"))
                .when(tripService).delete(5, 3);

        assertEquals("redirect:/trips/5?error=forbidden", controller.updateTrip(5, Map.of("name", "x"),
                List.of(3), null, null, session(3), new ExtendedModelMap()));
        assertEquals("redirect:/trips/5?error=forbidden", controller.deleteTrip(5, session(3)));
    }

    @Test
    void validationErrorsRedisplayTheFormWithTheEnteredValues() {
        when(tripService.create(eq(3), any())).thenThrow(new IllegalArgumentException("Give the trip a name"));
        when(groupService.getMyGroups(3)).thenReturn(List.of());
        ExtendedModelMap model = new ExtendedModelMap();

        String view = controller.createTrip(Map.of("groupId", "4", "destination", "Goa"), List.of(3),
                List.of("Travel"), List.of("500"), session(3), model);

        assertEquals("trip-form", view);
        assertEquals("Give the trip a name", model.get("error"));
        TripController.FormValues form = (TripController.FormValues) model.get("form");
        assertEquals("Goa", form.destination());
        assertEquals("500", form.categories().getFirst().amount());
    }

    @Test
    void estimateEndpointRejectsNonMembersAndBadDates() {
        when(estimateService.estimate(eq(4), eq(3), any(), any(), eq(0))).thenThrow(
                new TripService.TripAccessException(HttpStatus.FORBIDDEN, "You are not a member of this group."));

        ResponseEntity<?> forbidden = controller.estimate(4, null, null, 0, session(3));
        ResponseEntity<?> badDate = controller.estimate(4, "not-a-date", null, 0, session(3));

        assertEquals(403, forbidden.getStatusCode().value());
        assertEquals(400, badDate.getStatusCode().value());
    }

    @Test
    void expensesAddedFromATripAreLinkedAndReturnToTheTrip() {
        ExpenseService expenseService = mock(ExpenseService.class);
        GroupMemberService members = mock(GroupMemberService.class);
        ExpenseController expenses = new ExpenseController(expenseService, members, mock(UserService.class), tripService);
        when(members.isMember(4, 3)).thenReturn(true);
        when(members.getMembers(4)).thenReturn(List.of());
        Trip trip = new Trip();
        trip.setTripId(9);
        ExpenseGroup group = new ExpenseGroup();
        group.setGroupId(4);
        trip.setGroup(group);
        when(tripService.requireTripInGroup(9, 4, 3)).thenReturn(trip);
        Map<String, String> params = new HashMap<>(Map.of("tripId", "9"));

        String view = expenses.addExpense(4, "120.00", "Taxi", "EQUAL", "3", "Transport", "2026-12-01",
                params, session(3), new ExtendedModelMap());

        assertEquals("redirect:/trips/9?expenseAdded", view);
        ArgumentCaptor<Expense> saved = ArgumentCaptor.forClass(Expense.class);
        verify(expenseService).createExpense(saved.capture(), eq("EQUAL"), anyMap());
        assertEquals(9, saved.getValue().getTripId());
    }

    @Test
    void expensesCannotBeLinkedToATripTheUserMayNotEdit() {
        ExpenseService expenseService = mock(ExpenseService.class);
        GroupMemberService members = mock(GroupMemberService.class);
        ExpenseController expenses = new ExpenseController(expenseService, members, mock(UserService.class), tripService);
        when(members.isMember(4, 3)).thenReturn(true);
        when(members.getMembers(4)).thenReturn(List.of());
        when(tripService.requireTripInGroup(9, 4, 3)).thenThrow(
                new TripService.TripAccessException(HttpStatus.FORBIDDEN, "no"));
        ExtendedModelMap model = new ExtendedModelMap();

        String view = expenses.addExpense(4, "120.00", "Taxi", "EQUAL", "3", null, null,
                new HashMap<>(Map.of("tripId", "9")), session(3), model);

        assertEquals("add-expense", view);
        verify(expenseService, never()).createExpense(any(), any(), anyMap());
    }

    @Test
    void plainExpensesStayUnlinked() {
        ExpenseService expenseService = mock(ExpenseService.class);
        GroupMemberService members = mock(GroupMemberService.class);
        ExpenseController expenses = new ExpenseController(expenseService, members, mock(UserService.class), tripService);
        when(members.isMember(4, 3)).thenReturn(true);
        when(members.getMembers(4)).thenReturn(List.of());

        String view = expenses.addExpense(4, "120.00", "Taxi", "EQUAL", "3", null, null,
                new HashMap<>(), session(3), new ExtendedModelMap());

        assertEquals("redirect:/group/4", view);
        ArgumentCaptor<Expense> saved = ArgumentCaptor.forClass(Expense.class);
        verify(expenseService).createExpense(saved.capture(), eq("EQUAL"), anyMap());
        assertNull(saved.getValue().getTripId());
        verifyNoInteractions(tripService);
    }

    private HttpSession session(Integer userId) {
        HttpSession session = mock(HttpSession.class);
        if (userId != null) {
            User user = new User();
            user.setId(userId);
            when(session.getAttribute("loggedInUser")).thenReturn(user);
        }
        return session;
    }
}
