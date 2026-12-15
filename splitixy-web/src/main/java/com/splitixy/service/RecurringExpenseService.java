package com.splitixy.service;

import com.splitixy.entity.Expense;
import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.GroupMemberId;
import com.splitixy.entity.RecurringExpense;
import com.splitixy.entity.RecurringExpenseOccurrence;
import com.splitixy.entity.RecurringExpenseShare;
import com.splitixy.entity.User;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.ExpenseRepository;
import com.splitixy.repository.GroupMemberRepository;
import com.splitixy.repository.RecurringExpenseOccurrenceRepository;
import com.splitixy.repository.RecurringExpenseRepository;
import com.splitixy.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Recurring expense schedules. Group members may view a group's schedules; the schedule's
 * creator or the group's creator may edit, pause, resume, cancel or delete it. Edits apply
 * to future occurrences only; generated expenses are never changed or deleted from here.
 */
@Service
public class RecurringExpenseService {

    public static final int UPCOMING_DAYS = 7;
    private static final int MAX_INTERVAL = 99;

    private final RecurringExpenseRepository scheduleRepository;
    private final RecurringExpenseOccurrenceRepository occurrenceRepository;
    private final ExpenseRepository expenseRepository;
    private final GroupMemberRepository memberRepository;
    private final ExpenseGroupRepository groupRepository;
    private final UserRepository userRepository;

    public RecurringExpenseService(
            RecurringExpenseRepository scheduleRepository,
            RecurringExpenseOccurrenceRepository occurrenceRepository,
            ExpenseRepository expenseRepository,
            GroupMemberRepository memberRepository,
            ExpenseGroupRepository groupRepository,
            UserRepository userRepository) {
        this.scheduleRepository = scheduleRepository;
        this.occurrenceRepository = occurrenceRepository;
        this.expenseRepository = expenseRepository;
        this.memberRepository = memberRepository;
        this.groupRepository = groupRepository;
        this.userRepository = userRepository;
    }

    // ------------------------------------------------------------------ commands

    @Transactional
    public RecurringExpense create(Integer userId, Input input, LocalDate today) {
        if (input.groupId() == null || groupRepository.findById(input.groupId()).isEmpty()) {
            throw new IllegalArgumentException("Choose the group this expense belongs to");
        }
        requireMember(input.groupId(), userId);
        if (input.startDate() == null) {
            throw new IllegalArgumentException("Choose the first date");
        }
        if (input.startDate().isBefore(today)) {
            throw new IllegalArgumentException(
                    "The first date can't be in the past. Add past expenses as normal expenses.");
        }
        RecurringExpense schedule = new RecurringExpense();
        schedule.setGroupId(input.groupId());
        schedule.setCreatedBy(userId);
        applyDetails(schedule, input);
        applyRule(schedule, input);
        schedule.setAnchorDate(input.startDate());
        schedule.setNextIndex(0);
        schedule.setStatus(RecurringExpense.Status.ACTIVE);
        refreshNext(schedule);
        return scheduleRepository.save(schedule);
    }

    /** Applies to future occurrences only: expenses already generated are left as they are. */
    @Transactional
    public RecurringExpense update(Integer scheduleId, Integer userId, Input input, LocalDate today) {
        RecurringExpense schedule = getForManager(scheduleId, userId);
        if (schedule.getStatus() == RecurringExpense.Status.CANCELLED) {
            throw new IllegalArgumentException("A cancelled schedule can't be edited");
        }
        if (input.groupId() != null && !input.groupId().equals(schedule.getGroupId())) {
            throw new IllegalArgumentException("A recurring expense can't be moved to another group");
        }
        boolean ruleChanged = input.frequency() != schedule.getFrequency()
                || input.intervalCount() != schedule.getIntervalCount()
                || !Objects.equals(input.startDate(), schedule.getStartDate());
        if (ruleChanged && (input.startDate() == null || input.startDate().isBefore(today))) {
            throw new IllegalArgumentException(
                    "When you change the repeat rule, the first date must be today or later");
        }
        applyDetails(schedule, input);
        applyRule(schedule, input);
        if (ruleChanged) {
            schedule.setAnchorDate(input.startDate());
            schedule.setNextIndex(RecurrenceRule.firstIndexOnOrAfter(schedule.getFrequency(),
                    schedule.getIntervalCount(), schedule.getAnchorDate(), notBefore(schedule, today)));
        }
        if (schedule.getStatus() == RecurringExpense.Status.ENDED) {
            schedule.setStatus(RecurringExpense.Status.ACTIVE);
            schedule.setStatusReason(null);
            schedule.setNextIndex(Math.max(schedule.getNextIndex(), RecurrenceRule.firstIndexOnOrAfter(
                    schedule.getFrequency(), schedule.getIntervalCount(), schedule.getAnchorDate(),
                    notBefore(schedule, today))));
        }
        refreshNext(schedule);
        return schedule;
    }

    @Transactional
    public RecurringExpense pause(Integer scheduleId, Integer userId) {
        RecurringExpense schedule = getForManager(scheduleId, userId);
        if (schedule.getStatus() != RecurringExpense.Status.ACTIVE) {
            throw new IllegalArgumentException("Only an active schedule can be paused");
        }
        schedule.setStatus(RecurringExpense.Status.PAUSED);
        schedule.setStatusReason("Paused by " + nameOf(userId));
        schedule.setPausedBySystem(false);
        return schedule;
    }

    /** Resuming never backfills: the next occurrence is the first one from today. */
    @Transactional
    public RecurringExpense resume(Integer scheduleId, Integer userId, LocalDate today) {
        RecurringExpense schedule = getForManager(scheduleId, userId);
        if (schedule.getStatus() != RecurringExpense.Status.PAUSED) {
            throw new IllegalArgumentException("Only a paused schedule can be resumed");
        }
        List<String> missing = missingMembers(schedule);
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException(String.join(", ", missing)
                    + (missing.size() == 1 ? " is" : " are")
                    + " no longer in the group. Edit who pays and shares before resuming.");
        }
        schedule.setStatus(RecurringExpense.Status.ACTIVE);
        schedule.setStatusReason(null);
        schedule.setPausedBySystem(false);
        schedule.setNextIndex(Math.max(schedule.getNextIndex(), RecurrenceRule.firstIndexOnOrAfter(
                schedule.getFrequency(), schedule.getIntervalCount(), schedule.getAnchorDate(),
                notBefore(schedule, today))));
        refreshNext(schedule);
        return schedule;
    }

    @Transactional
    public RecurringExpense cancel(Integer scheduleId, Integer userId) {
        RecurringExpense schedule = getForManager(scheduleId, userId);
        if (schedule.getStatus() == RecurringExpense.Status.CANCELLED
                || schedule.getStatus() == RecurringExpense.Status.ENDED) {
            throw new IllegalArgumentException("This schedule has already stopped");
        }
        schedule.setStatus(RecurringExpense.Status.CANCELLED);
        schedule.setStatusReason("Cancelled by " + nameOf(userId));
        schedule.setPausedBySystem(false);
        schedule.setNextOccurrenceDate(null);
        return schedule;
    }

    /** Removes the schedule. Expenses it generated stay in the group, unlinked. */
    @Transactional
    public void delete(Integer scheduleId, Integer userId) {
        RecurringExpense schedule = getForManager(scheduleId, userId);
        expenseRepository.unlinkRecurring(scheduleId);
        occurrenceRepository.deleteBySchedule(scheduleId);
        scheduleRepository.delete(schedule);
    }

    // ------------------------------------------------------------------ queries

    @Transactional(readOnly = true)
    public RecurringExpense getForMember(Integer scheduleId, Integer userId) {
        RecurringExpense schedule = scheduleId == null ? null : scheduleRepository.findById(scheduleId).orElse(null);
        if (schedule == null) {
            throw new TripService.TripAccessException(HttpStatus.NOT_FOUND, "This recurring expense could not be found.");
        }
        requireMember(schedule.getGroupId(), userId);
        return schedule;
    }

    public boolean canManage(RecurringExpense schedule, Integer userId) {
        if (userId == null || !memberRepository.existsById(new GroupMemberId(schedule.getGroupId(), userId))) {
            return false;
        }
        if (Objects.equals(schedule.getCreatedBy(), userId)) {
            return true;
        }
        return groupRepository.findById(schedule.getGroupId())
                .map(group -> Objects.equals(group.getCreatedBy(), userId))
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public Overview overview(Integer userId, LocalDate today) {
        List<Summary> all = summaries(userId, today);
        LocalDate horizon = today.plusDays(UPCOMING_DAYS);
        return new Overview(
                all.stream().filter(s -> s.status() == RecurringExpense.Status.ACTIVE).toList(),
                all.stream().filter(s -> s.status() == RecurringExpense.Status.ACTIVE
                        && !s.nextDate().isBefore(today) && !s.nextDate().isAfter(horizon)).toList(),
                all.stream().filter(Summary::overdue).toList(),
                all.stream().filter(s -> s.status() == RecurringExpense.Status.PAUSED).toList(),
                all.stream().filter(s -> s.status() == RecurringExpense.Status.ENDED
                        || s.status() == RecurringExpense.Status.CANCELLED).toList());
    }

    /** Active schedules due within the next {@code days} days (overdue ones first). */
    @Transactional(readOnly = true)
    public List<Summary> upcoming(Integer userId, LocalDate today, int days) {
        LocalDate horizon = today.plusDays(days);
        return summaries(userId, today).stream()
                .filter(s -> s.status() == RecurringExpense.Status.ACTIVE && !s.nextDate().isAfter(horizon))
                .toList();
    }

    /** Schedules the system paused, for notifications. */
    @Transactional(readOnly = true)
    public List<Summary> systemPaused(Integer userId, LocalDate today) {
        return summaries(userId, today).stream()
                .filter(s -> s.status() == RecurringExpense.Status.PAUSED && s.pausedBySystem())
                .toList();
    }

    @Transactional(readOnly = true)
    public Detail detail(Integer scheduleId, Integer userId, LocalDate today) {
        RecurringExpense schedule = getForMember(scheduleId, userId);
        Set<Integer> people = new LinkedHashSet<>();
        people.add(schedule.getPaidBy());
        people.add(schedule.getCreatedBy());
        schedule.getShares().forEach(share -> people.add(share.getUserId()));
        Map<Integer, String> names = names(people);
        Set<Integer> members = memberIds(schedule.getGroupId());

        List<ShareRow> shares = schedule.getShares().stream()
                .map(share -> new ShareRow(share.getUserId(),
                        names.getOrDefault(share.getUserId(), "Former member"),
                        share.getAmount(), members.contains(share.getUserId())))
                .toList();

        List<RecurringExpenseOccurrence> occurrences =
                occurrenceRepository.findByRecurringExpenseIdOrderByOccurrenceDateDesc(scheduleId);
        Map<Integer, Expense> expenses = expenseRepository.findAllById(occurrences.stream()
                        .map(RecurringExpenseOccurrence::getExpenseId).filter(Objects::nonNull).toList())
                .stream().collect(Collectors.toMap(Expense::getExpenseId, Function.identity()));
        List<OccurrenceRow> rows = occurrences.stream()
                .map(occurrence -> {
                    Expense expense = occurrence.getExpenseId() == null ? null : expenses.get(occurrence.getExpenseId());
                    return new OccurrenceRow(occurrence.getOccurrenceDate(),
                            expense == null ? null : expense.getExpenseId(),
                            expense == null ? null : expense.getAmount(),
                            expense == null ? null : expense.getDescription());
                })
                .toList();

        String groupName = groupRepository.findById(schedule.getGroupId())
                .map(ExpenseGroup::getGroupName).orElse("Group");
        return new Detail(schedule, summary(schedule, groupName, names, today, userId), shares,
                RecurrenceRule.upcoming(schedule, 5), rows,
                names.getOrDefault(schedule.getCreatedBy(), "Former member"));
    }

    // ------------------------------------------------------------------ used by the generator

    /** Display names of the payer or participants who are no longer group members. */
    @Transactional(readOnly = true)
    public List<String> missingMembers(RecurringExpense schedule) {
        Set<Integer> members = memberIds(schedule.getGroupId());
        Set<Integer> needed = new LinkedHashSet<>();
        needed.add(schedule.getPaidBy());
        schedule.getShares().forEach(share -> needed.add(share.getUserId()));
        List<Integer> missing = needed.stream().filter(id -> !members.contains(id)).toList();
        if (missing.isEmpty()) {
            return List.of();
        }
        Map<Integer, String> names = names(new LinkedHashSet<>(missing));
        return missing.stream().map(id -> names.getOrDefault(id, "A former member")).toList();
    }

    /** Recomputes the next date from the index and marks the schedule ENDED past its end date. */
    static void refreshNext(RecurringExpense schedule) {
        if (schedule.getStatus() == RecurringExpense.Status.CANCELLED) {
            schedule.setNextOccurrenceDate(null);
            return;
        }
        LocalDate next = RecurrenceRule.occurrence(schedule.getFrequency(), schedule.getIntervalCount(),
                schedule.getAnchorDate(), schedule.getNextIndex());
        if (schedule.getEndDate() != null && next.isAfter(schedule.getEndDate())) {
            schedule.setStatus(RecurringExpense.Status.ENDED);
            schedule.setStatusReason("Reached its end date");
            schedule.setPausedBySystem(false);
            schedule.setNextOccurrenceDate(null);
        } else {
            schedule.setNextOccurrenceDate(next);
        }
    }

    // ------------------------------------------------------------------ helpers

    private List<Summary> summaries(Integer userId, LocalDate today) {
        List<Integer> groupIds = memberRepository.findByIdUserId(userId).stream()
                .map(member -> member.getId().getGroupId()).distinct().toList();
        if (groupIds.isEmpty()) {
            return List.of();
        }
        List<RecurringExpense> schedules =
                scheduleRepository.findByGroupIdInOrderByNextOccurrenceDateAscRecurringExpenseIdAsc(groupIds);
        Map<Integer, String> groupNames = groupRepository.findAllById(groupIds).stream()
                .collect(Collectors.toMap(ExpenseGroup::getGroupId, ExpenseGroup::getGroupName));
        Set<Integer> payers = schedules.stream().map(RecurringExpense::getPaidBy).collect(Collectors.toSet());
        Map<Integer, String> names = names(payers);
        Set<Integer> createdGroups = groupRepository.findAllById(groupIds).stream()
                .filter(group -> Objects.equals(group.getCreatedBy(), userId))
                .map(ExpenseGroup::getGroupId).collect(Collectors.toSet());
        return schedules.stream()
                .map(schedule -> summary(schedule, groupNames.getOrDefault(schedule.getGroupId(), "Group"),
                        names, today, Objects.equals(schedule.getCreatedBy(), userId)
                                || createdGroups.contains(schedule.getGroupId())))
                .sorted(Comparator.comparing((Summary s) -> s.nextDate() == null ? LocalDate.MAX : s.nextDate())
                        .thenComparing(Summary::description, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    private Summary summary(RecurringExpense schedule, String groupName, Map<Integer, String> names,
                            LocalDate today, Integer userId) {
        return summary(schedule, groupName, names, today, canManage(schedule, userId));
    }

    private Summary summary(RecurringExpense schedule, String groupName, Map<Integer, String> names,
                            LocalDate today, boolean canManage) {
        LocalDate next = schedule.getNextOccurrenceDate();
        boolean overdue = schedule.getStatus() == RecurringExpense.Status.ACTIVE && next != null && next.isBefore(today);
        return new Summary(schedule.getRecurringExpenseId(), schedule.getDescription(), schedule.getGroupId(),
                groupName, schedule.getAmount(), schedule.getCategory(),
                names.getOrDefault(schedule.getPaidBy(), "Former member"),
                RecurrenceRule.describe(schedule.getFrequency(), schedule.getIntervalCount(), schedule.getAnchorDate()),
                next, schedule.getEndDate(), schedule.getStatus(), schedule.getStatusReason(),
                schedule.isPausedBySystem(), overdue, canManage);
    }

    private void applyDetails(RecurringExpense schedule, Input input) {
        String description = input.description() == null ? "" : input.description().trim();
        if (description.isEmpty()) {
            throw new IllegalArgumentException("Enter a description");
        }
        if (description.length() > 255) {
            throw new IllegalArgumentException("Description must be at most 255 characters");
        }
        if (input.amount() == null) {
            throw new IllegalArgumentException("Enter the amount");
        }
        BigDecimal amount = input.amount().setScale(2, RoundingMode.HALF_UP);
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("The amount must be greater than zero");
        }
        if (amount.precision() > 19) {
            throw new IllegalArgumentException("Amount exceeds the supported currency range");
        }
        String category = input.category() == null || input.category().isBlank() ? null : input.category().trim();
        if (category != null && category.length() > 64) {
            throw new IllegalArgumentException("Category must be at most 64 characters");
        }
        String splitType = input.splitType();
        if (!"EQUAL".equals(splitType) && !"CUSTOM".equals(splitType)) {
            throw new IllegalArgumentException("Select equal or custom split");
        }
        Set<Integer> members = memberIds(schedule.getGroupId());
        if (input.paidBy() == null || !members.contains(input.paidBy())) {
            throw new IllegalArgumentException("The payer must be a member of the group");
        }
        Set<Integer> participants = input.participants() == null
                ? Set.of() : new LinkedHashSet<>(input.participants());
        if (participants.isEmpty() || participants.contains(null)) {
            throw new IllegalArgumentException("Choose who shares this expense");
        }
        if (!members.containsAll(participants)) {
            throw new IllegalArgumentException("Everyone sharing the expense must be in the group");
        }
        List<RecurringExpenseShare> shares = new ArrayList<>();
        if ("CUSTOM".equals(splitType)) {
            Map<Integer, BigDecimal> requested = input.shares() == null ? Map.of() : input.shares();
            BigDecimal total = BigDecimal.ZERO;
            for (Integer participant : participants) {
                BigDecimal share = requested.get(participant);
                if (share == null) {
                    throw new IllegalArgumentException("Enter a share for everyone who shares the expense");
                }
                share = share.setScale(2, RoundingMode.HALF_UP);
                if (share.signum() < 0) {
                    throw new IllegalArgumentException("Shares cannot be negative");
                }
                total = total.add(share);
                shares.add(new RecurringExpenseShare(participant, share));
            }
            if (total.compareTo(amount) != 0) {
                throw new IllegalArgumentException("Member shares must equal the expense total");
            }
        } else {
            participants.forEach(participant -> shares.add(new RecurringExpenseShare(participant, null)));
        }
        schedule.setDescription(description);
        schedule.setAmount(amount);
        schedule.setCategory(category);
        schedule.setSplitType(splitType);
        schedule.setPaidBy(input.paidBy());
        schedule.getShares().clear();
        schedule.getShares().addAll(shares);
    }

    private void applyRule(RecurringExpense schedule, Input input) {
        if (input.frequency() == null) {
            throw new IllegalArgumentException("Choose how often it repeats");
        }
        if (input.intervalCount() < 1 || input.intervalCount() > MAX_INTERVAL) {
            throw new IllegalArgumentException("Repeat every 1 to 99 periods");
        }
        if (input.startDate() == null) {
            throw new IllegalArgumentException("Choose the first date");
        }
        if (input.endDate() != null && input.endDate().isBefore(input.startDate())) {
            throw new IllegalArgumentException("The end date can't be before the first date");
        }
        schedule.setFrequency(input.frequency());
        schedule.setIntervalCount(input.intervalCount());
        schedule.setStartDate(input.startDate());
        schedule.setEndDate(input.endDate());
    }

    private static LocalDate notBefore(RecurringExpense schedule, LocalDate today) {
        LocalDate last = schedule.getLastGeneratedDate();
        return last != null && !last.isBefore(today) ? last.plusDays(1) : today;
    }

    private RecurringExpense getForManager(Integer scheduleId, Integer userId) {
        RecurringExpense schedule = getForMember(scheduleId, userId);
        if (!canManage(schedule, userId)) {
            throw new TripService.TripAccessException(HttpStatus.FORBIDDEN,
                    "Only the person who set this up or the group's creator can change it.");
        }
        return schedule;
    }

    private void requireMember(Integer groupId, Integer userId) {
        if (userId == null || !memberRepository.existsById(new GroupMemberId(groupId, userId))) {
            throw new TripService.TripAccessException(HttpStatus.FORBIDDEN, "You are not a member of this group.");
        }
    }

    private Set<Integer> memberIds(Integer groupId) {
        return memberRepository.findByIdGroupId(groupId).stream()
                .map(member -> member.getId().getUserId())
                .collect(Collectors.toSet());
    }

    private Map<Integer, String> names(Collection<Integer> ids) {
        Map<Integer, String> names = new HashMap<>();
        userRepository.findAllById(ids.stream().filter(Objects::nonNull).toList())
                .forEach(user -> names.put(user.getId(), displayName(user)));
        return names;
    }

    private String nameOf(Integer userId) {
        return userRepository.findById(userId).map(this::displayName).orElse("a member");
    }

    private String displayName(User user) {
        return user.getFullName() != null && !user.getFullName().isBlank() ? user.getFullName() : user.getEmail();
    }

    // ------------------------------------------------------------------ types

    public record Input(
            Integer groupId,
            String description,
            BigDecimal amount,
            String category,
            Integer paidBy,
            String splitType,
            List<Integer> participants,
            Map<Integer, BigDecimal> shares,
            RecurringExpense.Frequency frequency,
            int intervalCount,
            LocalDate startDate,
            LocalDate endDate) {

        public Input {
            shares = shares == null ? Map.of() : new LinkedHashMap<>(shares);
        }
    }

    public record Summary(
            Integer id,
            String description,
            Integer groupId,
            String groupName,
            BigDecimal amount,
            String category,
            String payerName,
            String rule,
            LocalDate nextDate,
            LocalDate endDate,
            RecurringExpense.Status status,
            String statusReason,
            boolean pausedBySystem,
            boolean overdue,
            boolean canManage) {
    }

    public record Overview(
            List<Summary> active,
            List<Summary> upcoming,
            List<Summary> overdue,
            List<Summary> paused,
            List<Summary> ended) {

        public int total() {
            return active.size() + paused.size() + ended.size();
        }
    }

    public record ShareRow(Integer userId, String name, BigDecimal amount, boolean stillMember) {
    }

    public record OccurrenceRow(LocalDate date, Integer expenseId, BigDecimal amount, String description) {
    }

    public record Detail(
            RecurringExpense schedule,
            Summary summary,
            List<ShareRow> shares,
            List<LocalDate> upcomingDates,
            List<OccurrenceRow> occurrences,
            String creatorName) {
    }
}
