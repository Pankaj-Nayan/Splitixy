package com.splitixy.controller;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.User;
import com.splitixy.repository.OAuthAccountRepository;
import com.splitixy.service.ExpenseGroupService;
import com.splitixy.service.GroupBudgetService;
import com.splitixy.service.NotificationService;
import com.splitixy.service.UserService;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;
import org.springframework.ui.ExtendedModelMap;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NavigationPagesControllerTest {

    @Test
    void newPagesRequireASignedInUser() {
        HttpSession session = mock(HttpSession.class);
        ExpenseGroupService groups = mock(ExpenseGroupService.class);
        GroupBudgetService budgets = mock(GroupBudgetService.class);
        NotificationService notifications = mock(NotificationService.class);

        assertEquals("redirect:/login",
                new GroupPickerController(groups).addExpense(session, new ExtendedModelMap()));
        assertEquals("redirect:/login",
                new GroupPickerController(groups).expenseAssistant(session, new ExtendedModelMap()));
        assertEquals("redirect:/login",
                new BudgetOverviewController(groups, budgets).budgets(session, new ExtendedModelMap()));
        AccountPagesController account = new AccountPagesController(
                notifications, mock(UserService.class), mock(OAuthAccountRepository.class), true);
        assertEquals("redirect:/login", account.notifications(session, new ExtendedModelMap()));
        assertEquals("redirect:/login", account.settings(session, new ExtendedModelMap()));
        verifyNoInteractions(groups, budgets, notifications);
    }

    @Test
    void pickerSkipsTheChoiceWhenTheUserHasOneGroup() {
        ExpenseGroupService groups = mock(ExpenseGroupService.class);
        HttpSession session = sessionFor(4);
        when(groups.getMyGroups(4)).thenReturn(List.of(group(11)));

        assertEquals("redirect:/group/11/expense/add",
                new GroupPickerController(groups).addExpense(session, new ExtendedModelMap()));
    }

    @Test
    void pickerListsOnlyTheUsersGroups() {
        ExpenseGroupService groups = mock(ExpenseGroupService.class);
        HttpSession session = sessionFor(4);
        when(groups.getMyGroups(4)).thenReturn(List.of(group(11), group(12)));
        ExtendedModelMap model = new ExtendedModelMap();

        assertEquals("choose-group", new GroupPickerController(groups).expenseAssistant(session, model));
        assertEquals(List.of(group(11).getGroupId(), group(12).getGroupId()),
                ((List<?>) model.get("groups")).stream().map(g -> ((ExpenseGroup) g).getGroupId()).toList());
        assertEquals("/expense/assistant", model.get("targetSuffix"));
    }

    private HttpSession sessionFor(int userId) {
        User user = new User();
        user.setId(userId);
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute("loggedInUser")).thenReturn(user);
        return session;
    }

    private ExpenseGroup group(int id) {
        ExpenseGroup group = new ExpenseGroup();
        group.setGroupId(id);
        group.setGroupName("Group " + id);
        return group;
    }
}
