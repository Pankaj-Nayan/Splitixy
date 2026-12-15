package com.splitixy.controller;

import com.splitixy.entity.Expense;
import com.splitixy.entity.User;
import com.splitixy.service.ExpenseService;
import com.splitixy.service.GroupMemberService;
import com.splitixy.service.UserService;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ui.ExtendedModelMap;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class ExpenseControllerSecurityTest {

    @Test
    void unauthenticatedRequestCannotCreateExpense() {
        ExpenseService expenseService = mock(ExpenseService.class);
        GroupMemberService membershipService = mock(GroupMemberService.class);
        UserService userService = mock(UserService.class);
        ExpenseController controller =
                new ExpenseController(expenseService, membershipService, userService);
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute("loggedInUser")).thenReturn(null);

        String result = controller.addExpense(
                7, "100.00", "Dinner", "EQUAL", "1",
                null, null, Map.of(), session, new ExtendedModelMap());

        assertEquals("redirect:/login", result);
        verifyNoInteractions(expenseService, membershipService);
    }

    @Test
    void nonMemberCannotSubmitExpenseForGroup() {
        ExpenseService expenseService = mock(ExpenseService.class);
        GroupMemberService membershipService = mock(GroupMemberService.class);
        UserService userService = mock(UserService.class);
        ExpenseController controller =
                new ExpenseController(expenseService, membershipService, userService);
        User user = new User();
        user.setId(5);
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute("loggedInUser")).thenReturn(user);
        when(membershipService.isMember(7, 5)).thenReturn(false);

        String result = controller.addExpense(
                7, "100.00", "Dinner", "EQUAL", "5",
                null, null, Map.of(), session, new ExtendedModelMap());

        assertEquals("redirect:/my-groups", result);
        verifyNoInteractions(expenseService);
    }

    @Test
    void expenseSubmissionPersistsSelectedGroupAndExpenseDate() {
        ExpenseService expenseService = mock(ExpenseService.class);
        GroupMemberService membershipService = mock(GroupMemberService.class);
        UserService userService = mock(UserService.class);
        ExpenseController controller =
                new ExpenseController(expenseService, membershipService, userService);
        User user = new User();
        user.setId(5);
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute("loggedInUser")).thenReturn(user);
        when(membershipService.isMember(7, 5)).thenReturn(true);
        when(membershipService.getMembers(7)).thenReturn(List.of());

        assertEquals("redirect:/group/7", controller.addExpense(
                7, "500.00", "Dinner", "EQUAL", "5", "Food",
                "2026-12-17", Map.of(), session, new ExtendedModelMap()));

        ArgumentCaptor<Expense> expenseCaptor = ArgumentCaptor.forClass(Expense.class);
        verify(expenseService).createExpense(expenseCaptor.capture(), eq("EQUAL"), anyMap());
        assertEquals(7, expenseCaptor.getValue().getGroupId());
        assertEquals(LocalDate.of(2026, 12, 17).atStartOfDay(),
                expenseCaptor.getValue().getExpenseDate());
        assertEquals("Food", expenseCaptor.getValue().getCategory());
    }
}
