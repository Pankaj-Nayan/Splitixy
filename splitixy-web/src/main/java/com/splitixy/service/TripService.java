package com.splitixy.service;

import com.splitixy.entity.Expense;
import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.ExpenseSplit;
import com.splitixy.entity.GroupMemberId;
import com.splitixy.entity.Trip;
import com.splitixy.entity.TripBudgetCategory;
import com.splitixy.entity.TripParticipant;
import com.splitixy.entity.User;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.ExpenseRepository;
import com.splitixy.repository.ExpenseSplitRepository;
import com.splitixy.repository.GroupMemberRepository;
import com.splitixy.repository.TripRepository;
import com.splitixy.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Trip Planner. Trips belong to a group; trip expenses are ordinary group expenses
 * (expenses.trip_id) created through ExpenseService, so balances, budgets and
 * analytics keep working through the existing logic.
 *
 * Access: any member of the trip's group may view it; only its participants or
 * its creator (while still a group member) may edit it; only the creator may delete it.
 */
@Service
public class TripService {

    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final int MAX_TRIP_DAYS = 366;

    private final TripRepository tripRepository;
    private final ExpenseGroupRepository groupRepository;
    private final GroupMemberRepository memberRepository;
    private final ExpenseRepository expenseRepository;
    private final ExpenseSplitRepository splitRepository;
    private final UserRepository userRepository;
    private final BalanceService balanceService;

    public TripService(
            TripRepository tripRepository,
            ExpenseGroupRepository groupRepository,
            GroupMemberRepository memberRepository,
            ExpenseRepository expenseRepository,
            ExpenseSplitRepository splitRepository,
            UserRepository userRepository,
            BalanceService balanceService) {
        this.tripRepository = tripRepository;
        this.groupRepository = groupRepository;
        this.memberRepository = memberRepository;
        this.expenseRepository = expenseRepository;
        this.splitRepository = splitRepository;
        this.userRepository = userRepository;
        this.balanceService = balanceService;
    }

    /** Same category vocabulary as the expense features. */
    public static List<String> categories() {
        return AiExpenseAssistantService.categories();
    }

    // ------------------------------------------------------------------ commands

    @Transactional
    public Trip create(Integer userId, TripInput input) {
        if (input == null || input.groupId() == null) {
            throw new IllegalArgumentException("Choose the group this trip belongs to");
        }
        ExpenseGroup group = groupRepository.findById(input.groupId())
                .orElseThrow(() -> new IllegalArgumentException("Choose the group this trip belongs to"));
        requireMember(group.getGroupId(), userId);
        Validated valid = validate(group.getGroupId(), input);

        Trip trip = new Trip();
        trip.setGroup(group);
        trip.setCreatedBy(userId);
        apply(trip, valid);
        valid.participantIds().forEach(id -> trip.getParticipants().add(new TripParticipant(trip, id)));
        valid.categories().forEach((name, amount) ->
                trip.getCategories().add(new TripBudgetCategory(trip, name, amount)));
        return tripRepository.save(trip);
    }

    @Transactional
    public Trip update(Integer tripId, Integer userId, TripInput input) {
        Trip trip = getForMember(tripId, userId);
        if (!canEdit(trip, userId)) {
            throw new TripAccessException(HttpStatus.FORBIDDEN,
                    "Only the trip's participants or its creator can edit it.");
        }
        Integer groupId = trip.getGroup().getGroupId();
        if (input.groupId() != null && !groupId.equals(input.groupId())) {
            throw new IllegalArgumentException("A trip can't be moved to another group");
        }
        Validated valid = validate(groupId, input);
        apply(trip, valid);

        // Diff the children instead of clear-and-insert so unique keys never collide in one flush.
        trip.getParticipants().removeIf(participant -> !valid.participantIds().contains(participant.getUserId()));
        Set<Integer> existing = trip.getParticipants().stream()
                .map(TripParticipant::getUserId)
                .collect(Collectors.toSet());
        valid.participantIds().stream()
                .filter(id -> !existing.contains(id))
                .forEach(id -> trip.getParticipants().add(new TripParticipant(trip, id)));

        Map<String, TripBudgetCategory> current = trip.getCategories().stream()
                .collect(Collectors.toMap(category -> key(category.getCategoryName()), Function.identity()));
        trip.getCategories().removeIf(category -> valid.categories().keySet().stream()
                .noneMatch(name -> key(name).equals(key(category.getCategoryName()))));
        valid.categories().forEach((name, amount) -> {
            TripBudgetCategory category = current.get(key(name));
            if (category != null) {
                category.setCategoryName(name);
                category.setAllocatedAmount(amount);
            } else {
                trip.getCategories().add(new TripBudgetCategory(trip, name, amount));
            }
        });
        return trip;
    }

    /** Deletes the plan only. Linked expenses stay as normal group expenses. */
    @Transactional
    public void delete(Integer tripId, Integer userId) {
        Trip trip = getForMember(tripId, userId);
        if (!Objects.equals(trip.getCreatedBy(), userId)) {
            throw new TripAccessException(HttpStatus.FORBIDDEN, "Only the trip's creator can delete it.");
        }
        expenseRepository.unlinkTrip(tripId);
        tripRepository.delete(trip);
    }

    // ------------------------------------------------------------------ queries

    @Transactional(readOnly = true)
    public Trip getForMember(Integer tripId, Integer userId) {
        Trip trip = tripId == null ? null : tripRepository.findById(tripId).orElse(null);
        if (trip == null) {
            throw new TripAccessException(HttpStatus.NOT_FOUND, "This trip could not be found.");
        }
        if (userId == null || !memberRepository.existsById(
                new GroupMemberId(trip.getGroup().getGroupId(), userId))) {
            throw new TripAccessException(HttpStatus.FORBIDDEN, "Only members of the trip's group can view it.");
        }
        // Initialise what the views need while the session is open.
        trip.getParticipants().size();
        trip.getCategories().size();
        trip.getGroup().getGroupName();
        return trip;
    }

    public boolean canEdit(Trip trip, Integer userId) {
        return userId != null && (Objects.equals(trip.getCreatedBy(), userId)
                || trip.getParticipants().stream().anyMatch(p -> userId.equals(p.getUserId())));
    }

    /**
     * Used when an expense is added from a trip: the trip must belong to that group, and
     * linking changes the trip's figures, so it needs the same right as editing the trip.
     */
    @Transactional(readOnly = true)
    public Trip requireTripInGroup(Integer tripId, Integer groupId, Integer userId) {
        Trip trip = getForMember(tripId, userId);
        if (!trip.getGroup().getGroupId().equals(groupId)) {
            throw new IllegalArgumentException("That trip belongs to a different group");
        }
        if (!canEdit(trip, userId)) {
            throw new TripAccessException(HttpStatus.FORBIDDEN,
                    "Only the trip's participants or its creator can add expenses to it.");
        }
        return trip;
    }

    @Transactional(readOnly = true)
    public List<TripSummary> listForUser(Integer userId) {
        List<Integer> groupIds = memberRepository.findByIdUserId(userId).stream()
                .map(member -> member.getId().getGroupId())
                .distinct()
                .toList();
        if (groupIds.isEmpty()) {
            return List.of();
        }
        List<Trip> trips = tripRepository.findByGroup_GroupIdInOrderByStartDateDescTripIdDesc(groupIds);
        Map<Integer, BigDecimal> spentByTrip = new HashMap<>();
        if (!trips.isEmpty()) {
            for (Expense expense : expenseRepository.findByTripIdIn(
                    trips.stream().map(Trip::getTripId).toList())) {
                if (expense.getAmount() != null) {
                    spentByTrip.merge(expense.getTripId(), expense.getAmount(), BigDecimal::add);
                }
            }
        }
        LocalDate today = LocalDate.now();
        return trips.stream()
                .map(trip -> new TripSummary(
                        trip.getTripId(),
                        trip.getName(),
                        trip.getDestination(),
                        trip.getGroup().getGroupId(),
                        trip.getGroup().getGroupName(),
                        trip.getStartDate(),
                        trip.getEndDate(),
                        trip.getDays(),
                        trip.statusOn(today),
                        trip.getParticipants().size(),
                        trip.getTotalBudget(),
                        spentByTrip.getOrDefault(trip.getTripId(), ZERO).setScale(2, RoundingMode.HALF_UP)))
                .toList();
    }

    @Transactional(readOnly = true)
    public TripDetail detail(Integer tripId, Integer userId) {
        Trip trip = getForMember(tripId, userId);
        Integer groupId = trip.getGroup().getGroupId();
        List<Expense> expenses = expenseRepository.findByTripIdOrderByExpenseDateDescExpenseIdDesc(tripId);
        Map<Integer, List<ExpenseSplit>> splits = expenses.isEmpty()
                ? Map.of()
                : splitRepository.findByExpenseIdIn(expenses.stream().map(Expense::getExpenseId).toList())
                        .stream()
                        .collect(Collectors.groupingBy(ExpenseSplit::getExpenseId));

        Set<Integer> people = new LinkedHashSet<>();
        trip.getParticipants().forEach(p -> people.add(p.getUserId()));
        expenses.forEach(e -> people.add(e.getPaidBy()));
        splits.values().forEach(list -> list.forEach(s -> people.add(s.getUserId())));
        Map<Integer, String> names = names(people);

        BigDecimal spent = ZERO;
        Map<Integer, BigDecimal> paid = new HashMap<>();
        Map<Integer, BigDecimal> shares = new HashMap<>();
        Map<String, BigDecimal> actualByCategory = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        Map<LocalDate, BigDecimal> byDay = new TreeMap<>();
        List<TripExpenseRow> rows = new ArrayList<>();
        for (Expense expense : expenses) {
            BigDecimal amount = expense.getAmount() == null ? ZERO : expense.getAmount();
            spent = spent.add(amount);
            if (expense.getPaidBy() != null) {
                paid.merge(expense.getPaidBy(), amount, BigDecimal::add);
            }
            for (ExpenseSplit split : splits.getOrDefault(expense.getExpenseId(), List.of())) {
                if (split.getAmountOwed() != null) {
                    shares.merge(split.getUserId(), split.getAmountOwed(), BigDecimal::add);
                }
            }
            String category = expense.getCategory() == null || expense.getCategory().isBlank()
                    ? "Uncategorised" : expense.getCategory();
            actualByCategory.merge(category, amount, BigDecimal::add);
            if (expense.getExpenseDate() != null) {
                byDay.merge(expense.getExpenseDate().toLocalDate(), amount, BigDecimal::add);
            }
            rows.add(new TripExpenseRow(expense.getExpenseId(), expense.getDescription(),
                    category, expense.getExpenseDate() == null ? null : expense.getExpenseDate().toLocalDate(),
                    amount.setScale(2, RoundingMode.HALF_UP),
                    names.getOrDefault(expense.getPaidBy(), "Former member")));
        }
        spent = spent.setScale(2, RoundingMode.HALF_UP);

        List<CategoryRow> categoryRows = new ArrayList<>();
        Set<String> seen = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (TripBudgetCategory allocation : trip.getCategories()) {
            BigDecimal actual = actualByCategory.getOrDefault(allocation.getCategoryName(), ZERO)
                    .setScale(2, RoundingMode.HALF_UP);
            categoryRows.add(categoryRow(allocation.getCategoryName(), allocation.getAllocatedAmount(), actual));
            seen.add(allocation.getCategoryName());
        }
        actualByCategory.forEach((name, actual) -> {
            if (!seen.contains(name)) {
                categoryRows.add(categoryRow(name, null, actual.setScale(2, RoundingMode.HALF_UP)));
            }
        });

        Set<Integer> participantIds = trip.getParticipants().stream()
                .map(TripParticipant::getUserId).collect(Collectors.toSet());
        List<PersonRow> personRows = people.stream()
                .map(id -> {
                    BigDecimal p = paid.getOrDefault(id, ZERO).setScale(2, RoundingMode.HALF_UP);
                    BigDecimal s = shares.getOrDefault(id, ZERO).setScale(2, RoundingMode.HALF_UP);
                    return new PersonRow(id, names.getOrDefault(id, "Former member"),
                            participantIds.contains(id), p, s, p.subtract(s));
                })
                .sorted(Comparator.comparing(PersonRow::participant).reversed()
                        .thenComparing(PersonRow::name))
                .toList();

        List<BalanceService.Debt> debts = List.of();
        String settlementError = null;
        try {
            debts = balanceService.calculateDebtsForExpenses(groupId, expenses);
        } catch (BalanceService.IncompleteExpenseDataException exception) {
            settlementError = exception.getMessage();
        }

        BigDecimal budget = trip.getTotalBudget();
        BigDecimal remaining = budget == null ? null : budget.subtract(spent).setScale(2, RoundingMode.HALF_UP);
        BigDecimal percent = budget == null || budget.signum() == 0 ? null
                : spent.multiply(HUNDRED).divide(budget, 1, RoundingMode.HALF_UP);

        return new TripDetail(
                trip,
                trip.statusOn(LocalDate.now()),
                canEdit(trip, userId),
                Objects.equals(trip.getCreatedBy(), userId),
                names.getOrDefault(trip.getCreatedBy(), nameOf(trip.getCreatedBy())),
                spent,
                remaining,
                percent,
                categoryRows,
                personRows,
                rows,
                debts,
                settlementError,
                byDay.entrySet().stream().map(e -> new DayPoint(e.getKey(), e.getValue())).toList());
    }

    /** Group members, for the participant picker. */
    @Transactional(readOnly = true)
    public List<User> membersOf(Integer groupId) {
        List<Integer> ids = memberRepository.findByIdGroupId(groupId).stream()
                .map(member -> member.getId().getUserId())
                .toList();
        return userRepository.findAllById(ids).stream()
                .sorted(Comparator.comparing(this::displayName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    // ------------------------------------------------------------------ helpers

    private Validated validate(Integer groupId, TripInput input) {
        String name = trimmed(input.name());
        if (name == null) {
            throw new IllegalArgumentException("Give the trip a name");
        }
        if (name.length() > 100) {
            throw new IllegalArgumentException("Trip name must be at most 100 characters");
        }
        String destination = trimmed(input.destination());
        if (destination == null) {
            throw new IllegalArgumentException("Enter the destination");
        }
        if (destination.length() > 120) {
            throw new IllegalArgumentException("Destination must be at most 120 characters");
        }
        if (input.startDate() == null || input.endDate() == null) {
            throw new IllegalArgumentException("Choose the trip's start and end dates");
        }
        if (input.endDate().isBefore(input.startDate())) {
            throw new IllegalArgumentException("The end date can't be before the start date");
        }
        if (ChronoUnit.DAYS.between(input.startDate(), input.endDate()) + 1 > MAX_TRIP_DAYS) {
            throw new IllegalArgumentException("A trip can last at most 366 days");
        }
        BigDecimal budget = input.totalBudget() == null ? null : money(input.totalBudget(), "Total budget");
        String notes = trimmed(input.notes());
        if (notes != null && notes.length() > 1000) {
            throw new IllegalArgumentException("Notes must be at most 1,000 characters");
        }

        Set<Integer> members = memberRepository.findByIdGroupId(groupId).stream()
                .map(member -> member.getId().getUserId())
                .collect(Collectors.toSet());
        Set<Integer> participants = input.participantIds() == null
                ? Set.of() : new LinkedHashSet<>(input.participantIds());
        if (participants.isEmpty() || participants.contains(null)) {
            throw new IllegalArgumentException("Choose at least one participant");
        }
        if (!members.containsAll(participants)) {
            throw new IllegalArgumentException("Every participant must be a member of the group");
        }

        Map<String, BigDecimal> categories = new LinkedHashMap<>();
        Set<String> keys = new java.util.HashSet<>();
        BigDecimal allocated = ZERO;
        if (input.categories() != null) {
            for (CategoryInput category : input.categories()) {
                String categoryName = trimmed(category.name());
                if (categoryName == null && category.amount() == null) {
                    continue;
                }
                if (categoryName == null) {
                    throw new IllegalArgumentException("Every category allocation needs a category");
                }
                if (categoryName.length() > 64) {
                    throw new IllegalArgumentException("Category names must be at most 64 characters");
                }
                if (category.amount() == null) {
                    throw new IllegalArgumentException("Enter an amount for " + categoryName);
                }
                BigDecimal amount = money(category.amount(), categoryName);
                if (amount.signum() <= 0) {
                    throw new IllegalArgumentException("Allocations must be greater than zero");
                }
                if (!keys.add(key(categoryName))) {
                    throw new IllegalArgumentException(categoryName + " is listed twice");
                }
                categories.put(categoryName, amount);
                allocated = allocated.add(amount);
            }
        }
        if (budget != null && allocated.compareTo(budget) > 0) {
            throw new IllegalArgumentException("Category allocations add up to more than the total budget");
        }
        return new Validated(name, destination, input.startDate(), input.endDate(), budget, notes,
                participants, categories);
    }

    private void apply(Trip trip, Validated valid) {
        trip.setName(valid.name());
        trip.setDestination(valid.destination());
        trip.setStartDate(valid.startDate());
        trip.setEndDate(valid.endDate());
        trip.setTotalBudget(valid.totalBudget());
        trip.setNotes(valid.notes());
    }

    private CategoryRow categoryRow(String name, BigDecimal allocated, BigDecimal actual) {
        BigDecimal remaining = allocated == null ? null : allocated.subtract(actual).setScale(2, RoundingMode.HALF_UP);
        BigDecimal percent = allocated == null || allocated.signum() == 0 ? null
                : actual.multiply(HUNDRED).divide(allocated, 1, RoundingMode.HALF_UP);
        return new CategoryRow(name, allocated, actual, remaining, percent);
    }

    private void requireMember(Integer groupId, Integer userId) {
        if (userId == null || !memberRepository.existsById(new GroupMemberId(groupId, userId))) {
            throw new TripAccessException(HttpStatus.FORBIDDEN, "You are not a member of this group.");
        }
    }

    private Map<Integer, String> names(Set<Integer> ids) {
        Map<Integer, String> names = new HashMap<>();
        userRepository.findAllById(ids.stream().filter(Objects::nonNull).toList())
                .forEach(user -> names.put(user.getId(), displayName(user)));
        return names;
    }

    private String nameOf(Integer userId) {
        return userId == null ? "Former member"
                : userRepository.findById(userId).map(this::displayName).orElse("Former member");
    }

    private String displayName(User user) {
        if (user.getFullName() != null && !user.getFullName().isBlank()) {
            return user.getFullName();
        }
        return user.getEmail() == null ? "Former member" : user.getEmail();
    }

    private static BigDecimal money(BigDecimal value, String label) {
        BigDecimal scaled = value.setScale(2, RoundingMode.HALF_UP);
        if (scaled.signum() < 0) {
            throw new IllegalArgumentException(label + " can't be negative");
        }
        if (scaled.precision() > 19) {
            throw new IllegalArgumentException(label + " is too large");
        }
        return scaled;
    }

    private static String trimmed(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String key(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------ types

    public record TripInput(
            Integer groupId,
            String name,
            String destination,
            LocalDate startDate,
            LocalDate endDate,
            BigDecimal totalBudget,
            String notes,
            List<Integer> participantIds,
            List<CategoryInput> categories) {
    }

    public record CategoryInput(String name, BigDecimal amount) {
    }

    private record Validated(
            String name,
            String destination,
            LocalDate startDate,
            LocalDate endDate,
            BigDecimal totalBudget,
            String notes,
            Set<Integer> participantIds,
            Map<String, BigDecimal> categories) {
    }

    public record TripSummary(
            Integer tripId,
            String name,
            String destination,
            Integer groupId,
            String groupName,
            LocalDate startDate,
            LocalDate endDate,
            long days,
            Trip.Status status,
            int participantCount,
            BigDecimal totalBudget,
            BigDecimal spent) {
    }

    public record TripDetail(
            Trip trip,
            Trip.Status status,
            boolean canEdit,
            boolean canDelete,
            String creatorName,
            BigDecimal spent,
            BigDecimal remaining,
            BigDecimal percentUsed,
            List<CategoryRow> categories,
            List<PersonRow> people,
            List<TripExpenseRow> expenses,
            List<BalanceService.Debt> debts,
            String settlementError,
            List<DayPoint> dailySpending) {
    }

    public record CategoryRow(
            String name, BigDecimal allocated, BigDecimal actual, BigDecimal remaining, BigDecimal percentUsed) {
    }

    public record PersonRow(
            Integer userId, String name, boolean participant, BigDecimal paid, BigDecimal share, BigDecimal net) {
    }

    public record TripExpenseRow(
            Integer expenseId, String description, String category, LocalDate date,
            BigDecimal amount, String payerName) {
    }

    public record DayPoint(LocalDate date, BigDecimal amount) {
    }

    public static class TripAccessException extends RuntimeException {
        private final HttpStatus status;

        public TripAccessException(HttpStatus status, String message) {
            super(message);
            this.status = status;
        }

        public HttpStatus getStatus() {
            return status;
        }
    }
}
