package com.splitixy.controller;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.RecurringExpense;
import com.splitixy.entity.RecurringExpenseShare;
import com.splitixy.entity.User;
import com.splitixy.service.ExpenseGroupService;
import com.splitixy.service.RecurringExpenseService;
import com.splitixy.service.TripService;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Controller
public class RecurringExpenseController {

    static final List<String> TABS = List.of("active", "upcoming", "overdue", "paused", "ended");

    private final RecurringExpenseService recurringExpenseService;
    private final ExpenseGroupService expenseGroupService;
    private final TripService tripService;

    public RecurringExpenseController(
            RecurringExpenseService recurringExpenseService,
            ExpenseGroupService expenseGroupService,
            TripService tripService) {
        this.recurringExpenseService = recurringExpenseService;
        this.expenseGroupService = expenseGroupService;
        this.tripService = tripService;
    }

    @GetMapping("/recurring")
    public String list(@RequestParam(required = false) String tab, HttpSession session, Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        String selected = tab != null && TABS.contains(tab) ? tab : "active";
        RecurringExpenseService.Overview overview = recurringExpenseService.overview(user.getId(), LocalDate.now());
        List<RecurringExpenseService.Summary> items = switch (selected) {
            case "upcoming" -> overview.upcoming();
            case "overdue" -> overview.overdue();
            case "paused" -> overview.paused();
            case "ended" -> overview.ended();
            default -> overview.active();
        };
        model.addAttribute("tab", selected);
        model.addAttribute("tabs", List.of(
                new Tab("active", "Active", overview.active().size()),
                new Tab("upcoming", "Next 7 days", overview.upcoming().size()),
                new Tab("overdue", "Overdue", overview.overdue().size()),
                new Tab("paused", "Paused", overview.paused().size()),
                new Tab("ended", "Ended", overview.ended().size())));
        model.addAttribute("items", items);
        model.addAttribute("total", overview.total());
        model.addAttribute("hasGroups", !expenseGroupService.getMyGroups(user.getId()).isEmpty());
        return "recurring";
    }

    @GetMapping("/recurring/new")
    public String newSchedule(@RequestParam(required = false) Integer groupId, HttpSession session, Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        List<ExpenseGroup> groups = expenseGroupService.getMyGroups(user.getId());
        Integer selected = groups.size() == 1 ? groups.getFirst().getGroupId() : groupId;
        formModel(model, groups, FormValues.empty(selected, user.getId()), "/recurring/new", null, null);
        return "recurring-form";
    }

    @PostMapping("/recurring/new")
    public String create(@RequestParam Map<String, String> params,
                         @RequestParam(name = "participantIds", required = false) List<Integer> participantIds,
                         HttpSession session, Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        FormValues values = FormValues.from(params, participantIds);
        try {
            RecurringExpense schedule = recurringExpenseService.create(user.getId(), values.toInput(), LocalDate.now());
            return "redirect:/recurring/" + schedule.getRecurringExpenseId() + "?created";
        } catch (IllegalArgumentException | TripService.TripAccessException exception) {
            formModel(model, expenseGroupService.getMyGroups(user.getId()), values, "/recurring/new",
                    exception.getMessage(), null);
            return "recurring-form";
        }
    }

    @GetMapping("/recurring/{id}")
    public String detail(@PathVariable Integer id, HttpSession session, Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        try {
            model.addAttribute("detail", recurringExpenseService.detail(id, user.getId(), LocalDate.now()));
            return "recurring-detail";
        } catch (TripService.TripAccessException exception) {
            return "redirect:/recurring?error=unavailable";
        }
    }

    @GetMapping("/recurring/{id}/edit")
    public String edit(@PathVariable Integer id, HttpSession session, Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        RecurringExpense schedule;
        try {
            schedule = recurringExpenseService.getForMember(id, user.getId());
        } catch (TripService.TripAccessException exception) {
            return "redirect:/recurring?error=unavailable";
        }
        if (!recurringExpenseService.canManage(schedule, user.getId())) {
            return "redirect:/recurring/" + id + "?error=forbidden";
        }
        if (schedule.getStatus() == RecurringExpense.Status.CANCELLED) {
            return "redirect:/recurring/" + id + "?error=cancelled";
        }
        formModel(model, groupsFor(schedule.getGroupId(), user.getId()), FormValues.of(schedule),
                "/recurring/" + id + "/edit", null, schedule);
        return "recurring-form";
    }

    @PostMapping("/recurring/{id}/edit")
    public String update(@PathVariable Integer id,
                         @RequestParam Map<String, String> params,
                         @RequestParam(name = "participantIds", required = false) List<Integer> participantIds,
                         HttpSession session, Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        FormValues values = FormValues.from(params, participantIds);
        try {
            recurringExpenseService.update(id, user.getId(), values.toInput(), LocalDate.now());
            return "redirect:/recurring/" + id + "?updated";
        } catch (TripService.TripAccessException exception) {
            return accessRedirect(id, exception);
        } catch (IllegalArgumentException exception) {
            RecurringExpense schedule = recurringExpenseService.getForMember(id, user.getId());
            formModel(model, groupsFor(schedule.getGroupId(), user.getId()), values,
                    "/recurring/" + id + "/edit", exception.getMessage(), schedule);
            return "recurring-form";
        }
    }

    @PostMapping("/recurring/{id}/pause")
    public String pause(@PathVariable Integer id, HttpSession session) {
        return action(id, session, "paused", userId -> recurringExpenseService.pause(id, userId));
    }

    @PostMapping("/recurring/{id}/resume")
    public String resume(@PathVariable Integer id, HttpSession session) {
        return action(id, session, "resumed", userId -> recurringExpenseService.resume(id, userId, LocalDate.now()));
    }

    @PostMapping("/recurring/{id}/cancel")
    public String cancel(@PathVariable Integer id, HttpSession session) {
        return action(id, session, "cancelled", userId -> recurringExpenseService.cancel(id, userId));
    }

    @PostMapping("/recurring/{id}/delete")
    public String delete(@PathVariable Integer id, HttpSession session) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        try {
            recurringExpenseService.delete(id, user.getId());
            return "redirect:/recurring?deleted";
        } catch (TripService.TripAccessException exception) {
            return accessRedirect(id, exception);
        }
    }

    private String action(Integer id, HttpSession session, String done, java.util.function.Consumer<Integer> change) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        try {
            change.accept(user.getId());
            return "redirect:/recurring/" + id + "?" + done;
        } catch (TripService.TripAccessException exception) {
            return accessRedirect(id, exception);
        } catch (IllegalArgumentException exception) {
            return "redirect:/recurring/" + id + "?problem="
                    + java.net.URLEncoder.encode(exception.getMessage(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private String accessRedirect(Integer id, TripService.TripAccessException exception) {
        return exception.getStatus().value() == 404
                ? "redirect:/recurring?error=unavailable"
                : "redirect:/recurring/" + id + "?error=forbidden";
    }

    private List<ExpenseGroup> groupsFor(Integer groupId, Integer userId) {
        return expenseGroupService.getMyGroups(userId).stream()
                .filter(group -> group.getGroupId().equals(groupId))
                .toList();
    }

    private void formModel(Model model, List<ExpenseGroup> groups, FormValues values, String action,
                           String error, RecurringExpense schedule) {
        model.addAttribute("groupOptions", groups.stream()
                .map(group -> new GroupOption(group.getGroupId(), group.getGroupName(),
                        tripService.membersOf(group.getGroupId()).stream()
                                .map(member -> new MemberOption(member.getId(),
                                        member.getFullName() == null || member.getFullName().isBlank()
                                                ? member.getEmail() : member.getFullName()))
                                .toList()))
                .toList());
        model.addAttribute("form", values);
        model.addAttribute("formAction", action);
        model.addAttribute("error", error);
        model.addAttribute("schedule", schedule);
        model.addAttribute("categories", TripService.categories());
        model.addAttribute("frequencies", RecurringExpense.Frequency.values());
        model.addAttribute("today", LocalDate.now());
    }

    private User sessionUser(HttpSession session) {
        Object value = session.getAttribute("loggedInUser");
        return value instanceof User user && user.getId() != null ? user : null;
    }

    public record Tab(String key, String label, int count) {
    }

    public record GroupOption(Integer groupId, String name, List<MemberOption> members) {
    }

    public record MemberOption(Integer userId, String name) {
    }

    /** Raw form values, kept as entered so the form can be shown again after a validation error. */
    public record FormValues(
            Integer groupId,
            String description,
            String amount,
            String category,
            Integer paidBy,
            String splitType,
            List<Integer> participantIds,
            Map<Integer, String> shares,
            String frequency,
            String intervalCount,
            String startDate,
            String endDate) {

        static FormValues empty(Integer groupId, Integer userId) {
            return new FormValues(groupId, "", "", "", userId, "EQUAL", List.of(), Map.of(), "MONTHLY", "1",
                    LocalDate.now().toString(), "");
        }

        static FormValues of(RecurringExpense schedule) {
            Map<Integer, String> shares = new LinkedHashMap<>();
            List<Integer> participants = new ArrayList<>();
            for (RecurringExpenseShare share : schedule.getShares()) {
                participants.add(share.getUserId());
                if (share.getAmount() != null) {
                    shares.put(share.getUserId(), share.getAmount().toPlainString());
                }
            }
            return new FormValues(schedule.getGroupId(), schedule.getDescription(),
                    schedule.getAmount().toPlainString(), schedule.getCategory() == null ? "" : schedule.getCategory(),
                    schedule.getPaidBy(), schedule.getSplitType(), participants, shares,
                    schedule.getFrequency().name(), String.valueOf(schedule.getIntervalCount()),
                    schedule.getStartDate().toString(),
                    schedule.getEndDate() == null ? "" : schedule.getEndDate().toString());
        }

        static FormValues from(Map<String, String> params, List<Integer> participantIds) {
            Map<Integer, String> shares = new LinkedHashMap<>();
            params.forEach((key, value) -> {
                if (key.startsWith("share_")) {
                    try {
                        shares.put(Integer.valueOf(key.substring("share_".length())), value);
                    } catch (NumberFormatException ignored) {
                        // not a member share field
                    }
                }
            });
            return new FormValues(integer(params.get("groupId")), params.getOrDefault("description", ""),
                    params.getOrDefault("amount", ""), params.getOrDefault("category", ""),
                    integer(params.get("paidBy")), params.getOrDefault("splitType", "EQUAL"),
                    participantIds == null ? List.of() : participantIds, shares,
                    params.getOrDefault("frequency", ""), params.getOrDefault("intervalCount", "1"),
                    params.getOrDefault("startDate", ""), params.getOrDefault("endDate", ""));
        }

        public boolean isParticipant(Integer userId) {
            return participantIds.isEmpty() || participantIds.contains(userId);
        }

        public String shareFor(Integer userId) {
            return shares.getOrDefault(userId, "");
        }

        RecurringExpenseService.Input toInput() {
            BigDecimal parsedAmount = decimal(amount, "Enter a valid amount");
            RecurringExpense.Frequency parsedFrequency;
            try {
                parsedFrequency = frequency == null || frequency.isBlank() ? null
                        : RecurringExpense.Frequency.valueOf(frequency);
            } catch (IllegalArgumentException exception) {
                throw new IllegalArgumentException("Choose how often it repeats");
            }
            int interval;
            try {
                interval = intervalCount == null || intervalCount.isBlank() ? 1 : Integer.parseInt(intervalCount.trim());
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException("Repeat every 1 to 99 periods");
            }
            LocalDate start;
            LocalDate end;
            try {
                start = startDate == null || startDate.isBlank() ? null : LocalDate.parse(startDate);
                end = endDate == null || endDate.isBlank() ? null : LocalDate.parse(endDate);
            } catch (DateTimeParseException exception) {
                throw new IllegalArgumentException("Enter valid dates");
            }
            Map<Integer, BigDecimal> parsedShares = new LinkedHashMap<>();
            if ("CUSTOM".equals(splitType)) {
                Set<Integer> included = Set.copyOf(participantIds);
                for (Map.Entry<Integer, String> entry : shares.entrySet()) {
                    if (included.contains(entry.getKey()) && entry.getValue() != null && !entry.getValue().isBlank()) {
                        parsedShares.put(entry.getKey(), decimal(entry.getValue(), "Enter valid member shares"));
                    }
                }
            }
            return new RecurringExpenseService.Input(groupId, description, parsedAmount, category, paidBy,
                    splitType, participantIds, parsedShares, parsedFrequency, interval, start, end);
        }

        private static BigDecimal decimal(String value, String message) {
            if (value == null || value.isBlank()) {
                return null;
            }
            try {
                return new BigDecimal(value.trim());
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException(message);
            }
        }

        private static Integer integer(String value) {
            try {
                return value == null || value.isBlank() ? null : Integer.valueOf(value.trim());
            } catch (NumberFormatException exception) {
                return null;
            }
        }
    }
}
