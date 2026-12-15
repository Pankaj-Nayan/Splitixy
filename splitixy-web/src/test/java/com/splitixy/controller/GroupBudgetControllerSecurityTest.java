package com.splitixy.controller;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.User;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.service.GroupBudgetService;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;
import org.springframework.ui.ExtendedModelMap;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class GroupBudgetControllerSecurityTest {

    @Test
    void unauthenticatedRequestCannotViewBudgets() {
        GroupBudgetService budgetService = mock(GroupBudgetService.class);
        ExpenseGroupRepository groupRepository = mock(ExpenseGroupRepository.class);
        GroupBudgetController controller = new GroupBudgetController(budgetService, groupRepository);
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute("loggedInUser")).thenReturn(null);

        assertEquals(
                "redirect:/login",
                controller.budgets(12, session, new ExtendedModelMap()));
        verifyNoInteractions(budgetService, groupRepository);
    }

    @Test
    void nonMemberCannotViewGroupBudgets() {
        GroupBudgetService budgetService = mock(GroupBudgetService.class);
        ExpenseGroupRepository groupRepository = mock(ExpenseGroupRepository.class);
        GroupBudgetController controller = new GroupBudgetController(budgetService, groupRepository);
        User user = user(5);
        HttpSession session = session(user);
        when(budgetService.getBudgets(12, 5))
                .thenThrow(new IllegalArgumentException("not a member"));

        assertEquals("redirect:/my-groups",
                controller.budgets(12, session, new ExtendedModelMap()));
        verifyNoInteractions(groupRepository);
    }

    @Test
    void groupMemberWhoIsNotCreatorCannotOpenBudgetForm() {
        GroupBudgetService budgetService = mock(GroupBudgetService.class);
        ExpenseGroupRepository groupRepository = mock(ExpenseGroupRepository.class);
        GroupBudgetController controller = new GroupBudgetController(budgetService, groupRepository);
        ExpenseGroup group = group(12, 1);
        when(budgetService.getBudgets(12, 5)).thenReturn(List.of());
        when(groupRepository.findById(12)).thenReturn(Optional.of(group));

        assertEquals(
                "redirect:/group/12/budgets?error=forbidden",
                controller.newBudget(12, session(user(5)), new ExtendedModelMap()));
    }

    private HttpSession session(User user) {
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute("loggedInUser")).thenReturn(user);
        return session;
    }

    private User user(Integer id) {
        User user = new User();
        user.setId(id);
        return user;
    }

    private ExpenseGroup group(Integer id, Integer creatorId) {
        ExpenseGroup group = new ExpenseGroup();
        group.setGroupId(id);
        group.setCreatedBy(creatorId);
        return group;
    }
}
