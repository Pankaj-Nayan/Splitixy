package com.splitixy.controller;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.Trip;
import com.splitixy.entity.TripBudgetCategory;
import com.splitixy.entity.TripParticipant;
import com.splitixy.entity.User;
import com.splitixy.service.ExpenseGroupService;
import com.splitixy.service.TripEstimateService;
import com.splitixy.service.TripService;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Controller
public class TripController {

    private final TripService tripService;
    private final TripEstimateService estimateService;
    private final ExpenseGroupService expenseGroupService;

    public TripController(
            TripService tripService,
            TripEstimateService estimateService,
            ExpenseGroupService expenseGroupService) {
        this.tripService = tripService;
        this.estimateService = estimateService;
        this.expenseGroupService = expenseGroupService;
    }

    @GetMapping("/trips")
    public String trips(HttpSession session, Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        List<TripService.TripSummary> trips = tripService.listForUser(user.getId());
        model.addAttribute("sections", List.of(
                new TripSection("ongoing", "Happening now",
                        trips.stream().filter(t -> t.status() == Trip.Status.ONGOING).toList()),
                new TripSection("upcoming", "Upcoming",
                        trips.stream().filter(t -> t.status() == Trip.Status.PLANNED)
                                .sorted(java.util.Comparator.comparing(TripService.TripSummary::startDate))
                                .toList()),
                new TripSection("past", "Past trips",
                        trips.stream().filter(t -> t.status() == Trip.Status.COMPLETED).toList())));
        model.addAttribute("tripCount", trips.size());
        model.addAttribute("hasGroups", !expenseGroupService.getMyGroups(user.getId()).isEmpty());
        return "trips";
    }

    @GetMapping("/trips/new")
    public String newTrip(
            @RequestParam(required = false) Integer groupId,
            HttpSession session,
            Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        List<ExpenseGroup> groups = expenseGroupService.getMyGroups(user.getId());
        FormValues values = FormValues.empty(groups.size() == 1 ? groups.getFirst().getGroupId() : groupId);
        formModel(model, groups, values, "/trips/new", null);
        return "trip-form";
    }

    @PostMapping("/trips/new")
    public String createTrip(@RequestParam Map<String, String> params,
                             @RequestParam(name = "participantIds", required = false) List<Integer> participantIds,
                             @RequestParam(name = "categoryName", required = false) List<String> categoryNames,
                             @RequestParam(name = "categoryAmount", required = false) List<String> categoryAmounts,
                             HttpSession session,
                             Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        FormValues values = FormValues.from(params, participantIds, categoryNames, categoryAmounts);
        try {
            Trip trip = tripService.create(user.getId(), values.toInput());
            return "redirect:/trips/" + trip.getTripId() + "?created";
        } catch (IllegalArgumentException | TripService.TripAccessException exception) {
            formModel(model, expenseGroupService.getMyGroups(user.getId()), values, "/trips/new",
                    exception.getMessage());
            return "trip-form";
        }
    }

    @GetMapping("/trips/{tripId}")
    public String trip(@PathVariable Integer tripId, HttpSession session, Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        try {
            model.addAttribute("detail", tripService.detail(tripId, user.getId()));
            return "trip-detail";
        } catch (TripService.TripAccessException exception) {
            return "redirect:/trips?error=unavailable";
        }
    }

    @GetMapping("/trips/{tripId}/edit")
    public String editTrip(@PathVariable Integer tripId, HttpSession session, Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        Trip trip;
        try {
            trip = tripService.getForMember(tripId, user.getId());
        } catch (TripService.TripAccessException exception) {
            return "redirect:/trips?error=unavailable";
        }
        if (!tripService.canEdit(trip, user.getId())) {
            return "redirect:/trips/" + tripId + "?error=forbidden";
        }
        formModel(model, List.of(trip.getGroup()), FormValues.of(trip), "/trips/" + tripId + "/edit", null);
        model.addAttribute("trip", trip);
        return "trip-form";
    }

    @PostMapping("/trips/{tripId}/edit")
    public String updateTrip(@PathVariable Integer tripId,
                             @RequestParam Map<String, String> params,
                             @RequestParam(name = "participantIds", required = false) List<Integer> participantIds,
                             @RequestParam(name = "categoryName", required = false) List<String> categoryNames,
                             @RequestParam(name = "categoryAmount", required = false) List<String> categoryAmounts,
                             HttpSession session,
                             Model model) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        FormValues values = FormValues.from(params, participantIds, categoryNames, categoryAmounts);
        try {
            tripService.update(tripId, user.getId(), values.toInput());
            return "redirect:/trips/" + tripId + "?updated";
        } catch (TripService.TripAccessException exception) {
            return exception.getStatus().value() == 404
                    ? "redirect:/trips?error=unavailable"
                    : "redirect:/trips/" + tripId + "?error=forbidden";
        } catch (IllegalArgumentException exception) {
            Trip trip = tripService.getForMember(tripId, user.getId());
            formModel(model, List.of(trip.getGroup()), values, "/trips/" + tripId + "/edit", exception.getMessage());
            model.addAttribute("trip", trip);
            return "trip-form";
        }
    }

    @PostMapping("/trips/{tripId}/delete")
    public String deleteTrip(@PathVariable Integer tripId, HttpSession session) {
        User user = sessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        try {
            tripService.delete(tripId, user.getId());
            return "redirect:/trips?deleted";
        } catch (TripService.TripAccessException exception) {
            return exception.getStatus().value() == 404
                    ? "redirect:/trips?error=unavailable"
                    : "redirect:/trips/" + tripId + "?error=forbidden";
        }
    }

    /** Live estimate for the trip form. Figures come only from the group's recorded expenses. */
    @GetMapping("/trips/estimate")
    @ResponseBody
    public ResponseEntity<?> estimate(
            @RequestParam Integer groupId,
            @RequestParam(required = false) String startDate,
            @RequestParam(required = false) String endDate,
            @RequestParam(required = false, defaultValue = "0") int participants,
            HttpSession session) {
        User user = sessionUser(session);
        if (user == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Sign in to see estimates."));
        }
        LocalDate start;
        LocalDate end;
        try {
            start = parseDate(startDate);
            end = parseDate(endDate);
        } catch (DateTimeParseException exception) {
            return ResponseEntity.badRequest().body(Map.of("message", "Enter valid dates."));
        }
        try {
            return ResponseEntity.ok(estimateService.estimate(groupId, user.getId(), start, end, participants));
        } catch (TripService.TripAccessException exception) {
            return ResponseEntity.status(exception.getStatus()).body(Map.of("message", exception.getMessage()));
        }
    }

    private void formModel(Model model, List<ExpenseGroup> groups, FormValues values, String action, String error) {
        List<GroupOption> options = groups.stream()
                .map(group -> new GroupOption(group.getGroupId(), group.getGroupName(),
                        tripService.membersOf(group.getGroupId()).stream()
                                .map(member -> new MemberOption(member.getId(),
                                        member.getFullName() == null || member.getFullName().isBlank()
                                                ? member.getEmail() : member.getFullName()))
                                .toList()))
                .toList();
        model.addAttribute("groupOptions", options);
        model.addAttribute("form", values);
        model.addAttribute("formAction", action);
        model.addAttribute("categories", TripService.categories());
        model.addAttribute("error", error);
        model.addAttribute("minExpenses", TripEstimateService.MIN_EXPENSES);
        model.addAttribute("minDays", TripEstimateService.MIN_DISTINCT_DAYS);
    }

    private static LocalDate parseDate(String value) {
        return value == null || value.isBlank() ? null : LocalDate.parse(value);
    }

    private User sessionUser(HttpSession session) {
        Object value = session.getAttribute("loggedInUser");
        return value instanceof User user && user.getId() != null ? user : null;
    }

    public record TripSection(String key, String title, List<TripService.TripSummary> trips) {
    }

    public record GroupOption(Integer groupId, String name, List<MemberOption> members) {
    }

    public record MemberOption(Integer userId, String name) {
    }

    public record CategoryValue(String name, String amount) {
    }

    /** Raw form values, kept as entered so the form can be re-shown after a validation error. */
    public record FormValues(
            Integer groupId,
            String name,
            String destination,
            String startDate,
            String endDate,
            String totalBudget,
            String notes,
            List<Integer> participantIds,
            List<CategoryValue> categories) {

        static FormValues empty(Integer groupId) {
            return new FormValues(groupId, "", "", "", "", "", "", List.of(),
                    List.of(new CategoryValue("", "")));
        }

        static FormValues of(Trip trip) {
            List<CategoryValue> categories = new ArrayList<>();
            for (TripBudgetCategory category : trip.getCategories()) {
                categories.add(new CategoryValue(category.getCategoryName(),
                        category.getAllocatedAmount().toPlainString()));
            }
            if (categories.isEmpty()) {
                categories.add(new CategoryValue("", ""));
            }
            return new FormValues(trip.getGroup().getGroupId(), trip.getName(), trip.getDestination(),
                    trip.getStartDate().toString(), trip.getEndDate().toString(),
                    trip.getTotalBudget() == null ? "" : trip.getTotalBudget().toPlainString(),
                    trip.getNotes() == null ? "" : trip.getNotes(),
                    trip.getParticipants().stream().map(TripParticipant::getUserId).toList(),
                    categories);
        }

        static FormValues from(Map<String, String> params, List<Integer> participantIds,
                               List<String> names, List<String> amounts) {
            List<CategoryValue> categories = new ArrayList<>();
            int rows = Math.max(names == null ? 0 : names.size(), amounts == null ? 0 : amounts.size());
            for (int i = 0; i < rows; i++) {
                categories.add(new CategoryValue(
                        names != null && i < names.size() ? names.get(i) : "",
                        amounts != null && i < amounts.size() ? amounts.get(i) : ""));
            }
            if (categories.isEmpty()) {
                categories.add(new CategoryValue("", ""));
            }
            Integer groupId;
            try {
                groupId = params.get("groupId") == null || params.get("groupId").isBlank()
                        ? null : Integer.valueOf(params.get("groupId"));
            } catch (NumberFormatException exception) {
                groupId = null;
            }
            return new FormValues(groupId, params.getOrDefault("name", ""), params.getOrDefault("destination", ""),
                    params.getOrDefault("startDate", ""), params.getOrDefault("endDate", ""),
                    params.getOrDefault("totalBudget", ""), params.getOrDefault("notes", ""),
                    participantIds == null ? List.of() : participantIds, categories);
        }

        TripService.TripInput toInput() {
            LocalDate start;
            LocalDate end;
            BigDecimal budget;
            try {
                start = parseDate(startDate);
                end = parseDate(endDate);
            } catch (DateTimeParseException exception) {
                throw new IllegalArgumentException("Enter valid trip dates");
            }
            try {
                budget = totalBudget == null || totalBudget.isBlank() ? null : new BigDecimal(totalBudget.trim());
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException("Enter a valid total budget");
            }
            List<TripService.CategoryInput> inputs = new ArrayList<>();
            for (CategoryValue category : categories) {
                BigDecimal amount;
                try {
                    amount = category.amount() == null || category.amount().isBlank()
                            ? null : new BigDecimal(category.amount().trim());
                } catch (NumberFormatException exception) {
                    throw new IllegalArgumentException("Enter a valid amount for each category");
                }
                inputs.add(new TripService.CategoryInput(category.name(), amount));
            }
            return new TripService.TripInput(groupId, name, destination, start, end, budget, notes,
                    participantIds, inputs);
        }
    }
}
