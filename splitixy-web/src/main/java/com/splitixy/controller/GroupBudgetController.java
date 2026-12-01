package com.splitixy.controller;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.GroupBudget;
import com.splitixy.entity.User;
import com.splitixy.service.GroupBudgetService;
import com.splitixy.service.GroupBudgetService.BudgetInput;
import com.splitixy.service.GroupBudgetService.CategoryInput;
import com.splitixy.service.GroupBudgetSummary;
import com.splitixy.repository.ExpenseGroupRepository;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Controller
public class GroupBudgetController {

    private final GroupBudgetService budgetService;
    private final ExpenseGroupRepository groupRepository;

    public GroupBudgetController(
            GroupBudgetService budgetService,
            ExpenseGroupRepository groupRepository) {
        this.budgetService = budgetService;
        this.groupRepository = groupRepository;
    }

    @GetMapping("/group/{groupId}/budgets")
    public String budgets(
            @PathVariable Integer groupId,
            HttpSession session,
            Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        try {
            List<GroupBudget> budgets = budgetService.getBudgets(groupId, user.getId());
            ExpenseGroup group = groupRepository.findById(groupId)
                    .orElseThrow(() -> new IllegalArgumentException("Group not found"));
            model.addAttribute("group", group);
            model.addAttribute("groupId", groupId);
            model.addAttribute("budgets", budgets);
            model.addAttribute("canManage", Objects.equals(group.getCreatedBy(), user.getId()));
            return "group-budgets";
        } catch (IllegalArgumentException exception) {
            return "redirect:/my-groups";
        }
    }

    @GetMapping("/group/{groupId}/budgets/new")
    public String newBudget(
            @PathVariable Integer groupId,
            HttpSession session,
            Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        ExpenseGroup group = authorizedGroup(groupId, user, true);
        if (group == null) {
            return "redirect:/group/" + groupId + "/budgets?error=forbidden";
        }
        addFormModel(group, null, List.of(new CategoryRow("", "")), model);
        return "group-budget-form";
    }

    @PostMapping("/group/{groupId}/budgets")
    public String createBudget(
            @PathVariable Integer groupId,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String totalAmount,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String description,
            @RequestParam(name = "categoryName", required = false) List<String> categoryNames,
            @RequestParam(name = "categoryAmount", required = false) List<String> categoryAmounts,
            HttpSession session,
            Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        ExpenseGroup group = authorizedGroup(groupId, user, true);
        if (group == null) {
            return "redirect:/group/" + groupId + "/budgets?error=forbidden";
        }
        try {
            budgetService.createBudget(groupId, user.getId(), input(
                    name, totalAmount, startDate, endDate, description,
                    categoryNames, categoryAmounts));
            return "redirect:/group/" + groupId + "/budgets";
        } catch (IllegalArgumentException exception) {
            addFormModel(group, null, formRows(
                    categoryNames, categoryAmounts), model);
            addSubmittedValues(name, totalAmount, startDate, endDate, description, model);
            model.addAttribute("error", exception.getMessage());
            return "group-budget-form";
        }
    }

    @GetMapping("/group/{groupId}/budgets/{budgetId}")
    public String budgetDashboard(
            @PathVariable Integer groupId,
            @PathVariable Integer budgetId,
            HttpSession session,
            Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        try {
            GroupBudgetSummary summary = budgetService.getSummary(
                    groupId, budgetId, user.getId());
            model.addAttribute("group", summary.budget().getGroup());
            model.addAttribute("groupId", groupId);
            model.addAttribute("summary", summary);
            model.addAttribute("budget", summary.budget());
            model.addAttribute("categoryLabels",
                    summary.categorySpending().stream()
                            .map(GroupBudgetSummary.SpendingPoint::label).toList());
            model.addAttribute("categoryValues",
                    summary.categorySpending().stream()
                            .map(GroupBudgetSummary.SpendingPoint::amount).toList());
            model.addAttribute("trendLabels",
                    summary.spendingTrend().stream()
                            .map(GroupBudgetSummary.SpendingPoint::label).toList());
            model.addAttribute("trendValues",
                    summary.spendingTrend().stream()
                            .map(GroupBudgetSummary.SpendingPoint::amount).toList());
            return "group-budget-dashboard";
        } catch (IllegalArgumentException exception) {
            return "redirect:/my-groups";
        }
    }

    @GetMapping("/group/{groupId}/budgets/{budgetId}/edit")
    public String editBudget(
            @PathVariable Integer groupId,
            @PathVariable Integer budgetId,
            HttpSession session,
            Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        try {
            GroupBudget budget = budgetService.getBudget(groupId, budgetId, user.getId());
            ExpenseGroup group = budget.getGroup();
            if (!Objects.equals(group.getCreatedBy(), user.getId())) {
                return "redirect:/group/" + groupId + "/budgets/" + budgetId
                        + "?error=forbidden";
            }
            addFormModel(group, budget, budget.getCategories().stream()
                    .map(category -> new CategoryRow(
                            category.getCategoryName(),
                            category.getAllocatedAmount().toPlainString()))
                    .toList(), model);
            model.addAttribute("budgetId", budgetId);
            return "group-budget-form";
        } catch (IllegalArgumentException exception) {
            return "redirect:/my-groups";
        }
    }

    @PostMapping("/group/{groupId}/budgets/{budgetId}/edit")
    public String updateBudget(
            @PathVariable Integer groupId,
            @PathVariable Integer budgetId,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String totalAmount,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false) String description,
            @RequestParam(name = "categoryName", required = false) List<String> categoryNames,
            @RequestParam(name = "categoryAmount", required = false) List<String> categoryAmounts,
            HttpSession session,
            Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        try {
            GroupBudget existing = budgetService.getBudget(groupId, budgetId, user.getId());
            ExpenseGroup group = existing.getGroup();
            if (!Objects.equals(group.getCreatedBy(), user.getId())) {
                return "redirect:/group/" + groupId + "/budgets/" + budgetId
                        + "?error=forbidden";
            }
            budgetService.updateBudget(groupId, budgetId, user.getId(), input(
                    name, totalAmount, startDate, endDate, description,
                    categoryNames, categoryAmounts));
            return "redirect:/group/" + groupId + "/budgets/" + budgetId;
        } catch (IllegalArgumentException exception) {
            ExpenseGroup group = groupRepository.findById(groupId).orElse(null);
            if (group == null || !Objects.equals(group.getCreatedBy(), user.getId())) {
                return "redirect:/my-groups";
            }
            addFormModel(group, null, formRows(categoryNames, categoryAmounts), model);
            model.addAttribute("budgetId", budgetId);
            model.addAttribute("formAction",
                    "/group/" + groupId + "/budgets/" + budgetId + "/edit");
            addSubmittedValues(name, totalAmount, startDate, endDate, description, model);
            model.addAttribute("error", exception.getMessage());
            return "group-budget-form";
        }
    }

    @PostMapping("/group/{groupId}/budgets/{budgetId}/delete")
    public String deleteBudget(
            @PathVariable Integer groupId,
            @PathVariable Integer budgetId,
            HttpSession session) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        try {
            budgetService.deleteBudget(groupId, budgetId, user.getId());
        } catch (IllegalArgumentException exception) {
            return "redirect:/my-groups";
        }
        return "redirect:/group/" + groupId + "/budgets";
    }

    private BudgetInput input(
            String name,
            String totalAmount,
            String startDate,
            String endDate,
            String description,
            List<String> categoryNames,
            List<String> categoryAmounts) {
        BigDecimal total = parseAmount(totalAmount, "Enter a valid total budget amount");
        LocalDate start = parseDate(startDate, "Enter a valid start date");
        LocalDate end = parseDate(endDate, "Enter a valid end date");
        List<CategoryInput> categories = new ArrayList<>();
        int rowCount = Math.max(
                categoryNames == null ? 0 : categoryNames.size(),
                categoryAmounts == null ? 0 : categoryAmounts.size());
        for (int index = 0; index < rowCount; index++) {
            String categoryName = categoryNames != null && index < categoryNames.size()
                    ? categoryNames.get(index)
                    : null;
            String rawAmount = categoryAmounts != null && index < categoryAmounts.size()
                    ? categoryAmounts.get(index)
                    : null;
            BigDecimal amount = rawAmount == null || rawAmount.isBlank()
                    ? null
                    : parseAmount(rawAmount, "Enter a valid category allocation");
            categories.add(new CategoryInput(categoryName, amount));
        }
        return new BudgetInput(name, total, start, end, description, categories);
    }

    private BigDecimal parseAmount(String amount, String error) {
        try {
            if (amount == null || amount.isBlank()) {
                throw new NumberFormatException();
            }
            return new BigDecimal(amount);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(error);
        }
    }

    private LocalDate parseDate(String date, String error) {
        try {
            return LocalDate.parse(date);
        } catch (DateTimeParseException | NullPointerException exception) {
            throw new IllegalArgumentException(error);
        }
    }

    private List<CategoryRow> formRows(
            List<String> categoryNames,
            List<String> categoryAmounts) {
        int rowCount = Math.max(
                categoryNames == null ? 0 : categoryNames.size(),
                categoryAmounts == null ? 0 : categoryAmounts.size());
        List<CategoryRow> rows = new ArrayList<>();
        for (int index = 0; index < rowCount; index++) {
            rows.add(new CategoryRow(
                    categoryNames != null && index < categoryNames.size()
                            ? categoryNames.get(index) : "",
                    categoryAmounts != null && index < categoryAmounts.size()
                            ? categoryAmounts.get(index) : ""));
        }
        return rows.isEmpty() ? List.of(new CategoryRow("", "")) : rows;
    }

    private void addFormModel(
            ExpenseGroup group,
            GroupBudget budget,
            List<CategoryRow> rows,
            Model model) {
        model.addAttribute("group", group);
        model.addAttribute("groupId", group.getGroupId());
        model.addAttribute("budget", budget);
        model.addAttribute("categoryRows", rows);
        Integer budgetId = budget == null ? null : budget.getBudgetId();
        model.addAttribute("budgetId", budgetId);
        model.addAttribute("formAction", budgetId == null
                ? "/group/" + group.getGroupId() + "/budgets"
                : "/group/" + group.getGroupId() + "/budgets/" + budgetId + "/edit");
        model.addAttribute("nameValue", budget == null ? "" : budget.getBudgetName());
        model.addAttribute("totalAmountValue",
                budget == null ? "" : budget.getTotalAmount().toPlainString());
        model.addAttribute("startDateValue",
                budget == null ? "" : budget.getStartDate().toString());
        model.addAttribute("endDateValue",
                budget == null ? "" : budget.getEndDate().toString());
        model.addAttribute("descriptionValue",
                budget == null || budget.getDescription() == null ? "" : budget.getDescription());
    }

    private void addSubmittedValues(
            String name,
            String totalAmount,
            String startDate,
            String endDate,
            String description,
            Model model) {
        model.addAttribute("nameValue", name);
        model.addAttribute("totalAmountValue", totalAmount);
        model.addAttribute("startDateValue", startDate);
        model.addAttribute("endDateValue", endDate);
        model.addAttribute("descriptionValue", description);
    }

    private ExpenseGroup authorizedGroup(
            Integer groupId,
            User user,
            boolean requireCreator) {
        try {
            budgetService.getBudgets(groupId, user.getId());
            ExpenseGroup group = groupRepository.findById(groupId).orElse(null);
            if (group == null || requireCreator
                    && !Objects.equals(group.getCreatedBy(), user.getId())) {
                return null;
            }
            return group;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private User sessionUser(HttpSession session) {
        Object currentUser = session.getAttribute("loggedInUser");
        return currentUser instanceof User user && user.getId() != null ? user : null;
    }

    public record CategoryRow(String name, String amount) {
    }
}
