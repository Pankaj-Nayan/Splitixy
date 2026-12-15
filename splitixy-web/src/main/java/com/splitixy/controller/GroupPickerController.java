package com.splitixy.controller;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.User;
import com.splitixy.service.ExpenseGroupService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;

/**
 * Entry points for per-group features reached from the sidebar or dashboard.
 * With exactly one group the user goes straight to it; otherwise they pick one.
 */
@Controller
public class GroupPickerController {

    private final ExpenseGroupService expenseGroupService;

    public GroupPickerController(ExpenseGroupService expenseGroupService) {
        this.expenseGroupService = expenseGroupService;
    }

    @GetMapping("/expenses/new")
    public String addExpense(HttpSession session, Model model) {
        return pick(session, model, "/expense/add", "expenses",
                "Add an expense", "Choose the group this expense belongs to.");
    }

    @GetMapping("/expense-assistant")
    public String expenseAssistant(HttpSession session, Model model) {
        return pick(session, model, "/expense/assistant", "assistant",
                "AI Expense Assistant", "Describe an expense in plain words. First, choose the group.");
    }

    private String pick(
            HttpSession session,
            Model model,
            String suffix,
            String navActive,
            String title,
            String subtitle) {
        Object value = session.getAttribute("loggedInUser");
        if (!(value instanceof User user) || user.getId() == null) {
            return "redirect:/login";
        }
        List<ExpenseGroup> groups = expenseGroupService.getMyGroups(user.getId());
        if (groups.size() == 1) {
            return "redirect:/group/" + groups.getFirst().getGroupId() + suffix;
        }
        model.addAttribute("groups", groups);
        model.addAttribute("targetSuffix", suffix);
        model.addAttribute("navActive", navActive);
        model.addAttribute("pageTitle", title);
        model.addAttribute("pageSubtitle", subtitle);
        return "choose-group";
    }
}
