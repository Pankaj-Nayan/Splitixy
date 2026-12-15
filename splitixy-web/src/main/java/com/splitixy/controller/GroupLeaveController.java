package com.splitixy.controller;

import com.splitixy.entity.User;
import com.splitixy.service.GroupLeaveService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class GroupLeaveController {

    private final GroupLeaveService groupLeaveService;

    public GroupLeaveController(GroupLeaveService groupLeaveService) {
        this.groupLeaveService = groupLeaveService;
    }

    @PostMapping("/group/{groupId}/leave")
    public String leave(@PathVariable Integer groupId, HttpSession session, RedirectAttributes redirect) {
        Object value = session.getAttribute("loggedInUser");
        if (!(value instanceof User user) || user.getId() == null) {
            return "redirect:/login";
        }
        try {
            GroupLeaveService.Result result = groupLeaveService.leave(groupId, user.getId());
            redirect.addFlashAttribute("leftGroup", result.groupName());
            redirect.addFlashAttribute("leftPausedSchedules", result.schedulesPaused());
            return "redirect:/my-groups";
        } catch (IllegalArgumentException exception) {
            redirect.addFlashAttribute("leaveError", exception.getMessage());
            return "redirect:/group/" + groupId;
        }
    }
}
