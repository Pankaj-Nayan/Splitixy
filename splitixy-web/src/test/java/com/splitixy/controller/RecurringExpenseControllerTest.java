package com.splitixy.controller;

import com.splitixy.entity.RecurringExpense;
import com.splitixy.entity.User;
import com.splitixy.service.ExpenseGroupService;
import com.splitixy.service.RecurringExpenseService;
import com.splitixy.service.TripService;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.ui.ExtendedModelMap;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RecurringExpenseControllerTest {

    private final RecurringExpenseService service = mock(RecurringExpenseService.class);
    private final ExpenseGroupService groups = mock(ExpenseGroupService.class);
    private final RecurringExpenseController controller =
            new RecurringExpenseController(service, groups, mock(TripService.class));

    @Test
    void signedOutVisitorsAreSentToLogin() {
        HttpSession session = session(null);
        assertEquals("redirect:/login", controller.list(null, session, new ExtendedModelMap()));
        assertEquals("redirect:/login", controller.newSchedule(null, session, new ExtendedModelMap()));
        assertEquals("redirect:/login", controller.detail(1, session, new ExtendedModelMap()));
        assertEquals("redirect:/login", controller.pause(1, session));
        assertEquals("redirect:/login", controller.resume(1, session));
        assertEquals("redirect:/login", controller.cancel(1, session));
        assertEquals("redirect:/login", controller.delete(1, session));
        verifyNoInteractions(service);
    }

    @Test
    void listShowsTheChosenTabAndFallsBackToActive() {
        RecurringExpenseService.Summary overdue = summary(true);
        when(service.overview(eq(3), any())).thenReturn(new RecurringExpenseService.Overview(
                List.of(overdue), List.of(), List.of(overdue), List.of(), List.of()));
        when(groups.getMyGroups(3)).thenReturn(List.of());

        ExtendedModelMap model = new ExtendedModelMap();
        assertEquals("recurring", controller.list("overdue", session(3), model));
        assertEquals("overdue", model.get("tab"));
        assertEquals(List.of(overdue), model.get("items"));

        ExtendedModelMap fallback = new ExtendedModelMap();
        controller.list("nonsense", session(3), fallback);
        assertEquals("active", fallback.get("tab"));
    }

    @Test
    void forbiddenChangesRedirectBackWithoutChanges() {
        doThrow(new TripService.TripAccessException(HttpStatus.FORBIDDEN, "no")).when(service).pause(4, 3);
        doThrow(new TripService.TripAccessException(HttpStatus.FORBIDDEN, "no")).when(service).delete(4, 3);
        doThrow(new TripService.TripAccessException(HttpStatus.NOT_FOUND, "no")).when(service).cancel(4, 3);
        when(service.detail(eq(4), eq(9), any())).thenThrow(
                new TripService.TripAccessException(HttpStatus.FORBIDDEN, "no"));

        assertEquals("redirect:/recurring/4?error=forbidden", controller.pause(4, session(3)));
        assertEquals("redirect:/recurring/4?error=forbidden", controller.delete(4, session(3)));
        assertEquals("redirect:/recurring?error=unavailable", controller.cancel(4, session(3)));
        assertEquals("redirect:/recurring?error=unavailable", controller.detail(4, session(9), new ExtendedModelMap()));
    }

    @Test
    void ruleProblemsAreShownOnTheDetailPage() {
        when(service.resume(eq(4), eq(3), any())).thenThrow(new IllegalArgumentException("Ravi is no longer in the group."));

        assertEquals("redirect:/recurring/4?problem=Ravi+is+no+longer+in+the+group.", controller.resume(4, session(3)));
    }

    @Test
    void membersWhoCannotManageDoNotGetTheEditForm() {
        RecurringExpense schedule = new RecurringExpense();
        schedule.setRecurringExpenseId(4);
        when(service.getForMember(4, 3)).thenReturn(schedule);
        when(service.canManage(schedule, 3)).thenReturn(false);

        assertEquals("redirect:/recurring/4?error=forbidden", controller.edit(4, session(3), new ExtendedModelMap()));
    }

    @Test
    void formValuesTurnIntoServiceInput() {
        RecurringExpenseController.FormValues values = RecurringExpenseController.FormValues.from(Map.ofEntries(
                Map.entry("groupId", "5"), Map.entry("description", "Wi-Fi"), Map.entry("amount", "999"),
                Map.entry("paidBy", "3"), Map.entry("splitType", "CUSTOM"), Map.entry("share_3", "600"),
                Map.entry("share_4", "399"), Map.entry("share_8", "1"), Map.entry("frequency", "MONTHLY"),
                Map.entry("intervalCount", "1"), Map.entry("startDate", "2027-01-05")), List.of(3, 4));

        RecurringExpenseService.Input input = values.toInput();

        assertEquals(5, input.groupId());
        assertEquals(RecurringExpense.Frequency.MONTHLY, input.frequency());
        assertEquals(Map.of(3, new BigDecimal("600"), 4, new BigDecimal("399")), input.shares());
        assertEquals(LocalDate.of(2027, 1, 5), input.startDate());
    }

    private RecurringExpenseService.Summary summary(boolean overdue) {
        return new RecurringExpenseService.Summary(4, "Rent", 5, "Flat", new BigDecimal("1500.00"), null, "Asha",
                "Every month on day 1", LocalDate.of(2026, 12, 1), null, RecurringExpense.Status.ACTIVE, null,
                false, overdue, true);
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
