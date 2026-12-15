package com.splitixy.controller;

import com.splitixy.entity.User;
import com.splitixy.service.GroupLeaveService;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GroupLeaveControllerTest {

    private final GroupLeaveService service = mock(GroupLeaveService.class);
    private final GroupLeaveController controller = new GroupLeaveController(service);

    @Test
    void signedOutVisitorsAreSentToLogin() {
        assertEquals("redirect:/login", controller.leave(5, mock(HttpSession.class), new RedirectAttributesModelMap()));
        verifyNoInteractions(service);
    }

    @Test
    void leavingReturnsToMyGroupsWithAConfirmation() {
        when(service.leave(5, 2)).thenReturn(new GroupLeaveService.Result("Goa trip", 1, 2));
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        assertEquals("redirect:/my-groups", controller.leave(5, session(2), redirect));
        assertEquals("Goa trip", redirect.getFlashAttributes().get("leftGroup"));
        assertEquals(2, redirect.getFlashAttributes().get("leftPausedSchedules"));
    }

    @Test
    void refusalsReturnToTheGroupWithTheReason() {
        when(service.leave(5, 2)).thenThrow(new IllegalArgumentException("You still owe ₹250.00 in this group."));
        RedirectAttributesModelMap redirect = new RedirectAttributesModelMap();

        assertEquals("redirect:/group/5", controller.leave(5, session(2), redirect));
        assertEquals("You still owe ₹250.00 in this group.", redirect.getFlashAttributes().get("leaveError"));
    }

    private HttpSession session(int userId) {
        HttpSession session = mock(HttpSession.class);
        User user = new User();
        user.setId(userId);
        when(session.getAttribute("loggedInUser")).thenReturn(user);
        return session;
    }
}
