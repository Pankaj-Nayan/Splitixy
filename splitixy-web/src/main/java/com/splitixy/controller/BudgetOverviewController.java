package com.splitixy.controller;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.GroupBudget;
import com.splitixy.entity.User;
import com.splitixy.service.ExpenseGroupService;
import com.splitixy.service.GroupBudgetService;
import com.splitixy.service.GroupBudgetSummary;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.ArrayList;
import java.util.List;

/** Cross-group budget overview. Budgets themselves stay managed per group. */
@Controller
public class BudgetOverviewController {

    private final ExpenseGroupService expenseGroupService;
    private final GroupBudgetService groupBudgetService;

    public BudgetOverviewController(
            ExpenseGroupService expenseGroupService,
            GroupBudgetService groupBudgetService) {
        this.expenseGroupService = expenseGroupService;
        this.groupBudgetService = groupBudgetService;
    }

    @GetMapping("/budgets")
    public String budgets(HttpSession session, Model model) {
        Object value = session.getAttribute("loggedInUser");
        if (!(value instanceof User user) || user.getId() == null) {
            return "redirect:/login";
        }
        List<GroupSection> sections = new ArrayList<>();
        int budgetCount = 0;
        for (ExpenseGroup group : expenseGroupService.getMyGroups(user.getId())) {
            List<GroupBudgetSummary> summaries = new ArrayList<>();
            try {
                for (GroupBudget budget : groupBudgetService.getBudgets(group.getGroupId(), user.getId())) {
                    summaries.add(groupBudgetService.getSummary(
                            group.getGroupId(), budget.getBudgetId(), user.getId()));
                }
            } catch (IllegalArgumentException exception) {
                continue;
            }
            budgetCount += summaries.size();
            sections.add(new GroupSection(
                    group,
                    user.getId().equals(group.getCreatedBy()),
                    summaries));
        }
        model.addAttribute("sections", sections);
        model.addAttribute("budgetCount", budgetCount);
        return "budgets";
    }

    public record GroupSection(ExpenseGroup group, boolean canManage, List<GroupBudgetSummary> budgets) {
    }
}
