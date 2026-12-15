package com.splitixy.controller;

import com.splitixy.entity.Expense;
import com.splitixy.entity.GroupMember;
import com.splitixy.entity.Trip;
import com.splitixy.entity.User;
import com.splitixy.service.ExpenseHistoryItem;
import com.splitixy.service.ExpenseService;
import com.splitixy.service.GroupMemberService;
import com.splitixy.service.TripService;
import com.splitixy.service.UserService;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Controller
public class ExpenseController {

    private final ExpenseService expenseService;
    private final GroupMemberService groupMemberService;
    private final UserService userService;
    private final TripService tripService;

    public ExpenseController(
            ExpenseService expenseService,
            GroupMemberService groupMemberService,
            UserService userService) {
        this(expenseService, groupMemberService, userService, null);
    }

    @Autowired
    public ExpenseController(
            ExpenseService expenseService,
            GroupMemberService groupMemberService,
            UserService userService,
            TripService tripService) {
        this.expenseService = expenseService;
        this.groupMemberService = groupMemberService;
        this.userService = userService;
        this.tripService = tripService;
    }

    @GetMapping("/group/{groupId}/expense/add")
    public String addExpensePage(
            @PathVariable Integer groupId,
            @RequestParam(required = false) Integer tripId,
            HttpSession session,
            Model model) {
        User user = getSessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        if (!groupMemberService.isMember(groupId, user.getId())) {
            return "redirect:/my-groups";
        }

        List<GroupMember> members = groupMemberService.getMembers(groupId);
        addExpenseFormModel(groupId, members, model);
        model.addAttribute("selectedPayerId", user.getId());
        model.addAttribute("splitType", "EQUAL");
        model.addAttribute("expenseDateValue", LocalDate.now());
        model.addAttribute("formAction", "/group/" + groupId + "/expense/add");
        addTrip(model, tripId, groupId, user.getId());
        return "add-expense";
    }

    @PostMapping("/group/{groupId}/expense/add")
    public String addExpense(
            @PathVariable Integer groupId,
            @RequestParam(required = false) String amount,
            @RequestParam(required = false) String description,
            @RequestParam(required = false) String splitType,
            @RequestParam(required = false) String paidBy,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String expenseDate,
            @RequestParam Map<String, String> params,
            HttpSession session,
            Model model) {
        User currentUser = getSessionUser(session);
        if (currentUser == null) {
            return "redirect:/login";
        }
        if (!groupMemberService.isMember(groupId, currentUser.getId())) {
            return "redirect:/my-groups";
        }

        List<GroupMember> members = groupMemberService.getMembers(groupId);
        Trip trip = null;
        if (params.get("tripId") != null && !params.get("tripId").isBlank()) {
            try {
                trip = tripService == null ? null : tripService.requireTripInGroup(
                        Integer.valueOf(params.get("tripId")), groupId, currentUser.getId());
            } catch (IllegalArgumentException | TripService.TripAccessException exception) {
                trip = null;
            }
            if (trip == null) {
                addExpenseFormModel(groupId, members, model);
                addFormValues(model, amount, description, splitType, paidBy, category,
                        expenseDate, new HashMap<>());
                model.addAttribute("error", "That trip isn't available in this group.");
                return "add-expense";
            }
            model.addAttribute("trip", trip);
        }
        Map<Integer, BigDecimal> shares = new HashMap<>();
        Map<String, String> displayedShares = new HashMap<>();
        BigDecimal parsedAmount = null;
        Integer payerId = currentUser.getId();
        try {
            if (amount == null || amount.isBlank()) {
                throw new NumberFormatException();
            }
            parsedAmount = new BigDecimal(amount);
            if (paidBy != null && !paidBy.isBlank()) {
                payerId = Integer.valueOf(paidBy);
            }
            if ("CUSTOM".equals(splitType)) {
                for (Map.Entry<String, String> parameter : params.entrySet()) {
                    if (!parameter.getKey().startsWith("amount_")) {
                        continue;
                    }
                    String memberId = parameter.getKey().substring("amount_".length());
                    displayedShares.put(memberId, parameter.getValue());
                    if (parameter.getValue() != null && !parameter.getValue().isBlank()) {
                        shares.put(Integer.valueOf(memberId),
                                new BigDecimal(parameter.getValue()));
                    }
                }
            }
        } catch (NumberFormatException exception) {
            addExpenseFormModel(groupId, members, model);
            addFormValues(model, amount, description, splitType, paidBy, category,
                    expenseDate, displayedShares);
            model.addAttribute("error", "Enter a valid amount, payer, and member share.");
            return "add-expense";
        }

        Expense expense = new Expense();
        expense.setGroupId(groupId);
        expense.setPaidBy(payerId);
        expense.setCreatedBy(currentUser.getId());
        expense.setAmount(parsedAmount);
        expense.setDescription(description);
        expense.setCategory(category);
        expense.setTripId(trip == null ? null : trip.getTripId());
        try {
            if (expenseDate != null && !expenseDate.isBlank()) {
                expense.setExpenseDate(LocalDate.parse(expenseDate).atStartOfDay());
            }
        } catch (DateTimeParseException exception) {
            addExpenseFormModel(groupId, members, model);
            addFormValues(model, amount, description, splitType, paidBy, category,
                    expenseDate, displayedShares);
            model.addAttribute("error", "Enter a valid expense date.");
            return "add-expense";
        }
        try {
            expenseService.createExpense(expense, splitType, shares);
            return trip == null
                    ? "redirect:/group/" + groupId
                    : "redirect:/trips/" + trip.getTripId() + "?expenseAdded";
        } catch (IllegalArgumentException exception) {
            addExpenseFormModel(groupId, members, model);
            addFormValues(model, amount, description, splitType, paidBy, category,
                    expenseDate, displayedShares);
            model.addAttribute("error", exception.getMessage());
            return "add-expense";
        }
    }

    @GetMapping("/group/{groupId}/expenses")
    public String groupExpenseHistory(
            @PathVariable Integer groupId,
            HttpSession session,
            Model model) {
        User user = getSessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        if (!groupMemberService.isMember(groupId, user.getId())) {
            return "redirect:/my-groups";
        }
        List<ExpenseHistoryItem> history = expenseService.getGroupHistory(groupId);
        model.addAttribute("history", history);
        model.addAttribute("groupId", groupId);
        model.addAttribute("manageableExpenseIds", manageableExpenseIds(
                history.stream().map(ExpenseHistoryItem::getExpenseId).toList(), user.getId(), model));
        return "expense-history";
    }

    @GetMapping("/group/{groupId}/expense/{expenseId}/edit")
    public String editExpensePage(
            @PathVariable Integer groupId,
            @PathVariable Integer expenseId,
            @RequestParam(required = false) Integer targetGroupId,
            HttpSession session,
            Model model) {
        User user = getSessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        Expense expense = expenseService.getExpenseById(expenseId);
        if (expense == null || !expenseService.canManageExpense(expenseId, user.getId())
                || !expense.getGroupId().equals(groupId)) {
            return "redirect:/my-groups";
        }
        int selectedGroupId = targetGroupId == null ? groupId : targetGroupId;
        if (expenseService.getGroupsForUser(user.getId()).stream()
                .noneMatch(group -> group.getGroupId().equals(selectedGroupId))) {
            return "redirect:/group/" + groupId;
        }

        List<GroupMember> members = groupMemberService.getMembers(selectedGroupId);
        addExpenseFormModel(selectedGroupId, members, model);
        model.addAttribute("formAction",
                "/group/" + groupId + "/expense/" + expenseId + "/edit");
        model.addAttribute("sourceGroupId", groupId);
        model.addAttribute("expenseId", expenseId);
        model.addAttribute("groupOptions", expenseService.getGroupsForUser(user.getId()));
        model.addAttribute("selectedGroupId", selectedGroupId);
        model.addAttribute("amountValue", expense.getAmount().toPlainString());
        model.addAttribute("descriptionValue", expense.getDescription());
        model.addAttribute("categoryValue", expense.getCategory());
        model.addAttribute("expenseDateValue", expense.getExpenseDate() == null
                ? "" : expense.getExpenseDate().toLocalDate().toString());
        model.addAttribute("selectedPayerId", expense.getPaidBy());
        model.addAttribute("splitType", selectedGroupId == groupId
                ? expense.getSplitType()
                : "EQUAL");
        model.addAttribute("customShares", selectedGroupId == groupId
                ? expenseService.getExpenseShares(expenseId)
                : Map.of());
        if (expenseService.involvesFormerMember(expense)) {
            model.addAttribute("error",
                    "This expense involves someone who has left the group, so it can't be changed or deleted.");
        }
        return "add-expense";
    }

    @PostMapping("/group/{groupId}/expense/{expenseId}/edit")
    public String updateExpense(
            @PathVariable Integer groupId,
            @PathVariable Integer expenseId,
            @RequestParam Integer targetGroupId,
            @RequestParam String amount,
            @RequestParam String description,
            @RequestParam String splitType,
            @RequestParam Integer paidBy,
            @RequestParam(required = false) String category,
            @RequestParam String expenseDate,
            @RequestParam Map<String, String> params,
            HttpSession session) {
        User user = getSessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        Map<Integer, BigDecimal> shares;
        BigDecimal parsedAmount;
        LocalDate parsedDate;
        try {
            parsedAmount = new BigDecimal(amount);
            parsedDate = LocalDate.parse(expenseDate);
            shares = parseShares(params);
        } catch (NumberFormatException | DateTimeParseException | NullPointerException exception) {
            return "redirect:/group/" + groupId + "/expense/" + expenseId + "/edit?error=invalid";
        }
        Expense updated = new Expense();
        updated.setGroupId(targetGroupId);
        updated.setPaidBy(paidBy);
        updated.setAmount(parsedAmount);
        updated.setDescription(description);
        updated.setCategory(category);
        updated.setExpenseDate(parsedDate.atStartOfDay());
        try {
            expenseService.updateExpense(expenseId, user.getId(), updated, splitType, shares);
            return "redirect:/group/" + targetGroupId;
        } catch (IllegalArgumentException exception) {
            return "redirect:/group/" + groupId + "/expense/" + expenseId + "/edit?error=invalid";
        }
    }

    @PostMapping("/group/{groupId}/expense/{expenseId}/delete")
    public String deleteExpense(
            @PathVariable Integer groupId,
            @PathVariable Integer expenseId,
            HttpSession session) {
        User user = getSessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        try {
            expenseService.deleteExpense(expenseId, user.getId());
        } catch (ExpenseService.ExpenseLockedException exception) {
            return "redirect:/group/" + groupId + "?expenseLocked";
        } catch (IllegalArgumentException exception) {
            return "redirect:/my-groups";
        }
        return "redirect:/group/" + groupId;
    }

    @GetMapping("/history")
    public String personalExpenseHistory(HttpSession session, Model model) {
        User user = getSessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        List<ExpenseHistoryItem> history = expenseService.getPersonalHistory(user.getId());
        model.addAttribute("history", history);
        model.addAttribute("manageableExpenseIds", manageableExpenseIds(
                history.stream().map(ExpenseHistoryItem::getExpenseId).toList(), user.getId(), model));
        model.addAttribute("personalHistory", true);
        return "expense-history";
    }

    private User getSessionUser(HttpSession session) {
        Object currentUser = session.getAttribute("loggedInUser");
        if (currentUser instanceof User user && user.getId() != null) {
            return user;
        }
        return null;
    }

    private void addTrip(Model model, Integer tripId, Integer groupId, Integer userId) {
        if (tripId == null || tripService == null) {
            return;
        }
        try {
            model.addAttribute("trip", tripService.requireTripInGroup(tripId, groupId, userId));
        } catch (IllegalArgumentException | TripService.TripAccessException exception) {
            model.addAttribute("error", "That trip isn't available in this group, so the expense won't be linked to it.");
        }
    }

    private void addExpenseFormModel(
            Integer groupId,
            List<GroupMember> members,
            Model model) {
        List<User> users = new ArrayList<>();
        for (GroupMember member : members) {
            User user = userService.getUserById(member.getId().getUserId());
            if (user != null) {
                users.add(user);
            }
        }
        model.addAttribute("groupId", groupId);
        model.addAttribute("users", users);
        model.addAttribute("formAction", "/group/" + groupId + "/expense/add");
    }

    private void addFormValues(
            Model model,
            String amount,
            String description,
            String splitType,
            String paidBy,
            String category,
            String expenseDate,
            Map<String, String> shares) {
        model.addAttribute("amountValue", amount);
        model.addAttribute("descriptionValue", description);
        model.addAttribute("splitType", splitType);
        model.addAttribute("selectedPayerId", paidBy);
        model.addAttribute("categoryValue", category);
        model.addAttribute("expenseDateValue", expenseDate);
        model.addAttribute("customShares", shares);
    }

    private Map<Integer, BigDecimal> parseShares(Map<String, String> params) {
        Map<Integer, BigDecimal> shares = new HashMap<>();
        for (Map.Entry<String, String> parameter : params.entrySet()) {
            if (parameter.getKey().startsWith("amount_")
                    && parameter.getValue() != null
                    && !parameter.getValue().isBlank()) {
                String memberId = parameter.getKey().substring("amount_".length());
                shares.put(Integer.valueOf(memberId), new BigDecimal(parameter.getValue()));
            }
        }
        return shares;
    }

    /** Expenses the user may edit or delete; locked ones (someone left the group) are left out. */
    private Set<Integer> manageableExpenseIds(List<Integer> expenseIds, Integer userId, Model model) {
        Set<Integer> manageable = expenseIds.stream()
                .filter(expenseId -> expenseService.canManageExpense(expenseId, userId))
                .collect(Collectors.toCollection(java.util.HashSet::new));
        Set<Integer> locked = expenseService.lockedExpenseIds(manageable);
        manageable.removeAll(locked);
        model.addAttribute("lockedExpenseIds", locked);
        return manageable;
    }
}
