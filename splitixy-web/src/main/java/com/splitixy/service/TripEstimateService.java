package com.splitixy.service;

import com.splitixy.entity.Expense;
import com.splitixy.entity.GroupMemberId;
import com.splitixy.entity.Trip;
import com.splitixy.repository.ExpenseRepository;
import com.splitixy.repository.GroupMemberRepository;
import com.splitixy.repository.TripRepository;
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
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Trip cost recommendations computed only from the group's recorded expenses.
 *
 * Method: average group spend per day over the actual date range of the group's
 * INR expenses (first to last expense date, inclusive). The trip estimate is
 *   per-day average × trip days × (trip participants ÷ group members).
 * With fewer than {@value #MIN_EXPENSES} expenses or fewer than
 * {@value #MIN_DISTINCT_DAYS} distinct expense dates the history is treated as
 * insufficient and no figure is produced.
 */
@Service
public class TripEstimateService {

    public static final int MIN_EXPENSES = 5;
    public static final int MIN_DISTINCT_DAYS = 3;
    private static final Set<String> TRAVEL_CATEGORIES = Set.of("travel", "accommodation", "transport");

    private final ExpenseRepository expenseRepository;
    private final GroupMemberRepository memberRepository;
    private final TripRepository tripRepository;

    public TripEstimateService(
            ExpenseRepository expenseRepository,
            GroupMemberRepository memberRepository,
            TripRepository tripRepository) {
        this.expenseRepository = expenseRepository;
        this.memberRepository = memberRepository;
        this.tripRepository = tripRepository;
    }

    @Transactional(readOnly = true)
    public Estimate estimate(
            Integer groupId,
            Integer userId,
            LocalDate startDate,
            LocalDate endDate,
            int participantCount) {
        if (groupId == null || userId == null
                || !memberRepository.existsById(new GroupMemberId(groupId, userId))) {
            throw new TripService.TripAccessException(HttpStatus.FORBIDDEN,
                    "You are not a member of this group.");
        }
        int memberCount = memberRepository.findByIdGroupId(groupId).size();
        Long tripDays = startDate == null || endDate == null || endDate.isBefore(startDate)
                ? null : ChronoUnit.DAYS.between(startDate, endDate) + 1;
        int participants = participantCount <= 0 ? memberCount : Math.min(participantCount, memberCount);

        List<Expense> history = expenseRepository.findByGroupIdOrderByExpenseDateDescExpenseIdDesc(groupId)
                .stream()
                .filter(expense -> expense.getAmount() != null && expense.getAmount().signum() > 0)
                .filter(expense -> expense.getExpenseDate() != null)
                .filter(expense -> expense.getCurrency() == null || "INR".equalsIgnoreCase(expense.getCurrency()))
                .toList();
        Set<LocalDate> days = new TreeSet<>();
        history.forEach(expense -> days.add(expense.getExpenseDate().toLocalDate()));
        List<PastTrip> pastTrips = pastTrips(groupId);
        TravelSpending travel = travelSpending(history);

        if (history.size() < MIN_EXPENSES || days.size() < MIN_DISTINCT_DAYS) {
            return new Estimate(false,
                    "Not enough history: estimates need at least " + MIN_EXPENSES + " expenses on "
                            + MIN_DISTINCT_DAYS + " different days. This group has " + history.size()
                            + (history.size() == 1 ? " expense" : " expenses") + " on " + days.size()
                            + (days.size() == 1 ? " day." : " days."),
                    history.size(), days.size(), null, null, null, memberCount, participants, tripDays,
                    null, null, null, null, List.of(), pastTrips, travel);
        }

        LocalDate first = ((TreeSet<LocalDate>) days).first();
        LocalDate last = ((TreeSet<LocalDate>) days).last();
        long spanDays = ChronoUnit.DAYS.between(first, last) + 1;
        BigDecimal total = history.stream().map(Expense::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal span = BigDecimal.valueOf(spanDays);
        BigDecimal perDay = total.divide(span, 2, RoundingMode.HALF_UP);
        BigDecimal perParticipantPerDay = memberCount == 0 ? null
                : total.divide(span.multiply(BigDecimal.valueOf(memberCount)), 2, RoundingMode.HALF_UP);

        BigDecimal estimatedTotal = null;
        String formula = null;
        if (tripDays != null) {
            // Uses the displayed (rounded) per-day figure so the formula shown in the UI multiplies out exactly.
            estimatedTotal = perDay.multiply(BigDecimal.valueOf(tripDays)).multiply(BigDecimal.valueOf(participants))
                    .divide(BigDecimal.valueOf(Math.max(memberCount, 1)), 2, RoundingMode.HALF_UP);
            formula = money(perDay) + " per day × " + tripDays
                    + (tripDays == 1 ? " day" : " days") + " × " + participants + "/" + memberCount
                    + " participants = " + money(estimatedTotal);
        }

        Map<String, BigDecimal> byCategory = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        history.stream()
                .filter(expense -> expense.getCategory() != null && !expense.getCategory().isBlank())
                .forEach(expense -> byCategory.merge(expense.getCategory().trim(), expense.getAmount(), BigDecimal::add));
        List<CategoryEstimate> categories = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> entry : byCategory.entrySet()) {
            BigDecimal categoryPerDay = entry.getValue().divide(span, 2, RoundingMode.HALF_UP);
            BigDecimal categoryEstimate = tripDays == null ? null
                    : categoryPerDay.multiply(BigDecimal.valueOf(tripDays)).multiply(BigDecimal.valueOf(participants))
                            .divide(BigDecimal.valueOf(Math.max(memberCount, 1)), 2, RoundingMode.HALF_UP);
            categories.add(new CategoryEstimate(entry.getKey(), categoryPerDay, categoryEstimate));
        }
        categories.sort(Comparator.comparing(CategoryEstimate::perDay).reversed());

        return new Estimate(true, null, history.size(), days.size(), first, last, spanDays,
                memberCount, participants, tripDays,
                total.setScale(2, RoundingMode.HALF_UP), perDay, perParticipantPerDay, estimatedTotal,
                categories, pastTrips, travel)
                .withFormula(formula);
    }

    private static String money(BigDecimal amount) {
        java.text.DecimalFormat format = new java.text.DecimalFormat("#,##0.00",
                java.text.DecimalFormatSymbols.getInstance(Locale.ROOT));
        return "₹" + format.format(amount);
    }

    private List<PastTrip> pastTrips(Integer groupId) {
        LocalDate today = LocalDate.now();
        List<Trip> trips = tripRepository.findByGroup_GroupIdOrderByStartDateDescTripIdDesc(groupId).stream()
                .filter(trip -> trip.statusOn(today) == Trip.Status.COMPLETED)
                .toList();
        if (trips.isEmpty()) {
            return List.of();
        }
        Map<Integer, BigDecimal> spent = new HashMap<>();
        expenseRepository.findByTripIdIn(trips.stream().map(Trip::getTripId).toList())
                .forEach(expense -> {
                    if (expense.getAmount() != null) {
                        spent.merge(expense.getTripId(), expense.getAmount(), BigDecimal::add);
                    }
                });
        return trips.stream()
                .filter(trip -> spent.containsKey(trip.getTripId()))
                .limit(5)
                .map(trip -> {
                    BigDecimal total = spent.get(trip.getTripId()).setScale(2, RoundingMode.HALF_UP);
                    return new PastTrip(trip.getTripId(), trip.getName(), trip.getDestination(),
                            trip.getStartDate(), trip.getDays(), trip.getParticipants().size(), total,
                            total.divide(BigDecimal.valueOf(trip.getDays()), 2, RoundingMode.HALF_UP));
                })
                .toList();
    }

    private TravelSpending travelSpending(List<Expense> history) {
        List<Expense> travel = history.stream()
                .filter(expense -> expense.getCategory() != null
                        && TRAVEL_CATEGORIES.contains(expense.getCategory().trim().toLowerCase(Locale.ROOT)))
                .toList();
        BigDecimal total = travel.stream().map(Expense::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        return new TravelSpending(travel.size(), total);
    }

    public record Estimate(
            boolean sufficientHistory,
            String insufficientReason,
            int expenseCount,
            int distinctDays,
            LocalDate historyStart,
            LocalDate historyEnd,
            Long historyDays,
            int groupMembers,
            int participants,
            Long tripDays,
            BigDecimal historyTotal,
            BigDecimal averagePerDay,
            BigDecimal averagePerParticipantPerDay,
            BigDecimal estimatedTotal,
            List<CategoryEstimate> categories,
            List<PastTrip> pastTrips,
            TravelSpending travelSpending,
            String formula) {

        Estimate(boolean sufficientHistory, String insufficientReason, int expenseCount, int distinctDays,
                 LocalDate historyStart, LocalDate historyEnd, Long historyDays, int groupMembers,
                 int participants, Long tripDays, BigDecimal historyTotal, BigDecimal averagePerDay,
                 BigDecimal averagePerParticipantPerDay, BigDecimal estimatedTotal,
                 List<CategoryEstimate> categories, List<PastTrip> pastTrips, TravelSpending travelSpending) {
            this(sufficientHistory, insufficientReason, expenseCount, distinctDays, historyStart, historyEnd,
                    historyDays, groupMembers, participants, tripDays, historyTotal, averagePerDay,
                    averagePerParticipantPerDay, estimatedTotal, categories, pastTrips, travelSpending, null);
        }

        Estimate withFormula(String value) {
            return new Estimate(sufficientHistory, insufficientReason, expenseCount, distinctDays,
                    historyStart, historyEnd, historyDays, groupMembers, participants, tripDays, historyTotal,
                    averagePerDay, averagePerParticipantPerDay, estimatedTotal, categories, pastTrips,
                    travelSpending, value);
        }
    }

    public record CategoryEstimate(String category, BigDecimal perDay, BigDecimal estimate) {
    }

    public record PastTrip(Integer tripId, String name, String destination, LocalDate startDate,
                           long days, int participants, BigDecimal spent, BigDecimal perDay) {
    }

    public record TravelSpending(int expenseCount, BigDecimal total) {
    }
}
