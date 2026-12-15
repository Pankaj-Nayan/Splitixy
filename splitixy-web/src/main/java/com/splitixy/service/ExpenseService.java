package com.splitixy.service;

import com.splitixy.entity.Expense;
import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.ExpenseSplit;
import com.splitixy.entity.GroupMember;
import com.splitixy.entity.GroupMemberId;
import com.splitixy.entity.User;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.ExpenseRepository;
import com.splitixy.repository.ExpenseSplitRepository;
import com.splitixy.repository.GroupMemberRepository;
import com.splitixy.service.ExpenseHistoryItem.Share;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class ExpenseService {

    private static final BigDecimal CENT = new BigDecimal("0.01");

    private final ExpenseRepository expenseRepository;
    private final ExpenseSplitRepository expenseSplitRepository;
    private final GroupMemberRepository groupMemberRepository;
    private final ExpenseGroupRepository expenseGroupRepository;
    private final UserService userService;

    public ExpenseService(
            ExpenseRepository expenseRepository,
            ExpenseSplitRepository expenseSplitRepository,
            GroupMemberRepository groupMemberRepository,
            ExpenseGroupRepository expenseGroupRepository,
            UserService userService) {
        this.expenseRepository = expenseRepository;
        this.expenseSplitRepository = expenseSplitRepository;
        this.groupMemberRepository = groupMemberRepository;
        this.expenseGroupRepository = expenseGroupRepository;
        this.userService = userService;
    }

    private com.splitixy.repository.GroupDepartureRepository groupDepartureRepository;

    /** Optional so existing constructors and tests keep working. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setGroupDepartureRepository(
            com.splitixy.repository.GroupDepartureRepository groupDepartureRepository) {
        this.groupDepartureRepository = groupDepartureRepository;
    }

    @Transactional(readOnly = true)
    public List<ExpenseGroup> getGroupsForUser(Integer userId) {
        List<Integer> groupIds = groupMemberRepository.findByIdUserId(userId).stream()
                .map(membership -> membership.getId().getGroupId())
                .distinct()
                .toList();
        return expenseGroupRepository.findAllById(groupIds);
    }

    @Transactional(readOnly = true)
    public Map<Integer, BigDecimal> getExpenseShares(Integer expenseId) {
        return expenseSplitRepository.findByExpenseId(expenseId).stream()
                .collect(Collectors.toMap(
                        ExpenseSplit::getUserId,
                        ExpenseSplit::getAmountOwed,
                        (first, ignored) -> first));
    }

    @Transactional
    public Expense createExpense(
            Expense expense,
            String splitType,
            Map<Integer, BigDecimal> requestedShares) {
        return createExpense(expense, splitType, requestedShares, null);
    }

    @Transactional
    public Expense createExpense(
            Expense expense,
            String splitType,
            Map<Integer, BigDecimal> requestedShares,
            Set<Integer> requestedParticipants) {
        Map<Integer, BigDecimal> shares =
                prepareExpense(expense, splitType, requestedShares, requestedParticipants);
        Expense savedExpense = expenseRepository.save(expense);
        saveSplits(savedExpense, shares);
        return savedExpense;
    }

    @Transactional
    public Expense updateExpense(
            Integer expenseId,
            Integer userId,
            Expense updatedExpense,
            String splitType,
            Map<Integer, BigDecimal> requestedShares) {
        Expense existingExpense = expenseRepository.findById(expenseId)
                .orElseThrow(() -> new IllegalArgumentException("Expense not found"));
        requireExpenseManager(existingExpense, userId);
        requireNoFormerMembers(existingExpense);
        if (!groupMemberRepository.existsById(
                new GroupMemberId(updatedExpense.getGroupId(), userId))) {
            throw new IllegalArgumentException("You must belong to the selected group");
        }
        Map<Integer, BigDecimal> shares =
                prepareExpense(updatedExpense, splitType, requestedShares, null);
        updatedExpense.setExpenseId(expenseId);
        updatedExpense.setCreatedBy(existingExpense.getCreatedBy());
        // Keep the trip link unless the expense moved to another group.
        updatedExpense.setTripId(Objects.equals(existingExpense.getGroupId(), updatedExpense.getGroupId())
                ? existingExpense.getTripId()
                : null);
        // A generated expense stays traceable to its schedule after edits.
        updatedExpense.setRecurringExpenseId(existingExpense.getRecurringExpenseId());
        Expense savedExpense = expenseRepository.save(updatedExpense);
        expenseSplitRepository.deleteByExpenseId(expenseId);
        saveSplits(savedExpense, shares);
        return savedExpense;
    }

    @Transactional
    public void deleteExpense(Integer expenseId, Integer userId) {
        Expense expense = expenseRepository.findById(expenseId)
                .orElseThrow(() -> new IllegalArgumentException("Expense not found"));
        requireExpenseManager(expense, userId);
        requireNoFormerMembers(expense);
        expenseSplitRepository.deleteByExpenseId(expenseId);
        expenseRepository.delete(expense);
    }

    @Transactional(readOnly = true)
    public boolean canManageExpense(Integer expenseId, Integer userId) {
        Expense expense = expenseRepository.findById(expenseId).orElse(null);
        if (expense == null || !groupMemberRepository.existsById(
                new GroupMemberId(expense.getGroupId(), userId))) {
            return false;
        }
        ExpenseGroup group = expenseGroupRepository.findById(expense.getGroupId()).orElse(null);
        return group != null && (Objects.equals(expense.getCreatedBy(), userId)
                || Objects.equals(group.getCreatedBy(), userId));
    }

    private Map<Integer, BigDecimal> prepareExpense(
            Expense expense,
            String splitType,
            Map<Integer, BigDecimal> requestedShares,
            Set<Integer> requestedParticipants) {
        BigDecimal amount = normalizeAmount(expense.getAmount());
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("Expense amount must be positive");
        }
        if (expense.getDescription() == null || expense.getDescription().isBlank()) {
            throw new IllegalArgumentException("Expense description is required");
        }
        if (expense.getDescription().trim().length() > 255) {
            throw new IllegalArgumentException("Description must be at most 255 characters");
        }
        if (expense.getCategory() != null) {
            String category = expense.getCategory().trim();
            if (category.length() > 64) {
                throw new IllegalArgumentException("Category must be at most 64 characters");
            }
            expense.setCategory(category.isBlank() ? null : category);
        }
        if (!"EQUAL".equals(splitType) && !"CUSTOM".equals(splitType)) {
            throw new IllegalArgumentException("Select equal or custom split");
        }

        List<GroupMember> members =
                groupMemberRepository.findByIdGroupId(expense.getGroupId());
        if (members.isEmpty()) {
            throw new IllegalArgumentException("Group has no members");
        }
        Set<Integer> memberIds = members.stream()
                .map(member -> member.getId().getUserId())
                .collect(Collectors.toSet());
        if (expense.getPaidBy() == null || !memberIds.contains(expense.getPaidBy())) {
            throw new IllegalArgumentException("The selected payer is not a group member");
        }

        if (requestedParticipants != null
                && (requestedParticipants.isEmpty()
                || requestedParticipants.stream().anyMatch(Objects::isNull))) {
            throw new IllegalArgumentException(
                    "Select valid group members who share the expense");
        }
        Set<Integer> participantIds = requestedParticipants == null
                ? memberIds
                : Set.copyOf(requestedParticipants);
        if (participantIds.isEmpty() || !memberIds.containsAll(participantIds)) {
            throw new IllegalArgumentException(
                    "Every selected participant must belong to the group");
        }

        Map<Integer, BigDecimal> shares = "EQUAL".equals(splitType)
                ? calculateEqualShares(amount, participantIds)
                : validateCustomShares(amount, requestedShares, memberIds);
        if (requestedParticipants != null
                && "CUSTOM".equals(splitType)
                && !shares.keySet().equals(participantIds)) {
            throw new IllegalArgumentException(
                    "Enter a share for every selected participant and no other members");
        }

        expense.setAmount(amount);
        expense.setDescription(expense.getDescription().trim());
        expense.setSplitType(splitType);
        return shares;
    }

    private void saveSplits(Expense expense, Map<Integer, BigDecimal> shares) {
        for (Map.Entry<Integer, BigDecimal> share : shares.entrySet()) {
            ExpenseSplit expenseSplit = new ExpenseSplit();
            expenseSplit.setExpenseId(expense.getExpenseId());
            expenseSplit.setUserId(share.getKey());
            expenseSplit.setAmountOwed(share.getValue());
            expenseSplitRepository.save(expenseSplit);
        }
    }

    /**
     * Someone who left the group was settled up at that point. Changing or deleting an expense
     * they paid for or shared would leave them owing or owed money outside the group.
     */
    private void requireNoFormerMembers(Expense expense) {
        if (involvesFormerMember(expense)) {
            throw new ExpenseLockedException(
                    "This expense involves someone who has left the group, so it can't be changed or deleted");
        }
    }

    @Transactional(readOnly = true)
    public boolean involvesFormerMember(Expense expense) {
        if (groupDepartureRepository == null || expense == null) {
            return false;
        }
        Set<Integer> departed = groupDepartureRepository.findByGroupId(expense.getGroupId()).stream()
                .map(com.splitixy.entity.GroupDeparture::getUserId)
                .filter(id -> !groupMemberRepository.existsById(new GroupMemberId(expense.getGroupId(), id)))
                .collect(Collectors.toSet());
        if (departed.isEmpty()) {
            return false;
        }
        return departed.contains(expense.getPaidBy())
                || expenseSplitRepository.findByExpenseId(expense.getExpenseId()).stream()
                        .anyMatch(split -> departed.contains(split.getUserId()));
    }

    /**
     * The ids, among those given, of expenses whose payer or a participant has left the group.
     * One query per kind of data, for list pages.
     */
    @Transactional(readOnly = true)
    public Set<Integer> lockedExpenseIds(java.util.Collection<Integer> expenseIds) {
        if (groupDepartureRepository == null || expenseIds == null || expenseIds.isEmpty()) {
            return Set.of();
        }
        List<Expense> expenses = expenseRepository.findAllById(expenseIds);
        Map<Integer, Set<Integer>> departedByGroup = new java.util.HashMap<>();
        for (Integer groupId : expenses.stream().map(Expense::getGroupId).distinct().toList()) {
            Set<Integer> departed = groupDepartureRepository.findByGroupId(groupId).stream()
                    .map(com.splitixy.entity.GroupDeparture::getUserId)
                    .filter(id -> !groupMemberRepository.existsById(new GroupMemberId(groupId, id)))
                    .collect(Collectors.toSet());
            if (!departed.isEmpty()) {
                departedByGroup.put(groupId, departed);
            }
        }
        if (departedByGroup.isEmpty()) {
            return Set.of();
        }
        List<Expense> candidates = expenses.stream()
                .filter(expense -> departedByGroup.containsKey(expense.getGroupId()))
                .toList();
        Map<Integer, List<ExpenseSplit>> splits = expenseSplitRepository.findByExpenseIdIn(
                        candidates.stream().map(Expense::getExpenseId).toList()).stream()
                .collect(Collectors.groupingBy(ExpenseSplit::getExpenseId));
        Set<Integer> locked = new java.util.HashSet<>();
        for (Expense expense : candidates) {
            Set<Integer> departed = departedByGroup.get(expense.getGroupId());
            if (departed.contains(expense.getPaidBy())
                    || splits.getOrDefault(expense.getExpenseId(), List.of()).stream()
                            .anyMatch(split -> departed.contains(split.getUserId()))) {
                locked.add(expense.getExpenseId());
            }
        }
        return locked;
    }

    /** An IllegalArgumentException, so existing callers keep handling it as before. */
    public static class ExpenseLockedException extends IllegalArgumentException {
        public ExpenseLockedException(String message) {
            super(message);
        }
    }

    private void requireExpenseManager(Expense expense, Integer userId) {
        if (!groupMemberRepository.existsById(
                new GroupMemberId(expense.getGroupId(), userId))) {
            throw new IllegalArgumentException("You are not a member of this group");
        }
        ExpenseGroup group = expenseGroupRepository.findById(expense.getGroupId())
                .orElseThrow(() -> new IllegalArgumentException("Group not found"));
        if (!Objects.equals(expense.getCreatedBy(), userId)
                && !Objects.equals(group.getCreatedBy(), userId)) {
            throw new IllegalArgumentException(
                    "Only the expense creator or group creator can manage this expense");
        }
    }

    public List<Expense> getExpensesByGroup(Integer groupId) {
        return expenseRepository.findByGroupIdOrderByExpenseDateDescExpenseIdDesc(groupId);
    }

    public List<Expense> getExpensesForGroups(List<Integer> groupIds) {
        if (groupIds.isEmpty()) {
            return List.of();
        }
        return expenseRepository.findByGroupIdInOrderByExpenseDateDescExpenseIdDesc(groupIds);
    }

    public List<ExpenseHistoryItem> getGroupHistory(Integer groupId) {
        ExpenseGroup group = expenseGroupRepository.findById(groupId).orElse(null);
        String groupName = group == null ? "Unavailable group" : group.getGroupName();
        return createHistoryItems(
                getExpensesByGroup(groupId),
                Set.of(),
                groupName);
    }

    public List<ExpenseHistoryItem> getPersonalHistory(Integer userId) {
        List<Integer> groupIds = groupMemberRepository.findByIdUserId(userId)
                .stream()
                .map(membership -> membership.getId().getGroupId())
                .distinct()
                .toList();
        if (groupIds.isEmpty()) {
            return List.of();
        }
        return createHistoryItems(
                expenseRepository.findByGroupIdInOrderByExpenseDateDescExpenseIdDesc(groupIds),
                Set.of(userId),
                null);
    }

    public Expense getExpenseById(Integer expenseId) {
        return expenseRepository.findById(expenseId).orElse(null);
    }

    private Map<Integer, BigDecimal> validateCustomShares(
            BigDecimal expenseAmount,
            Map<Integer, BigDecimal> requestedShares,
            Set<Integer> memberIds) {
        if (requestedShares == null || requestedShares.isEmpty()) {
            throw new IllegalArgumentException("Enter at least one member share");
        }
        Map<Integer, BigDecimal> shares = new LinkedHashMap<>();
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        for (Map.Entry<Integer, BigDecimal> entry : requestedShares.entrySet()) {
            Integer userId = entry.getKey();
            BigDecimal share = entry.getValue();
            if (userId == null || !memberIds.contains(userId)) {
                throw new IllegalArgumentException("A selected share is not for a group member");
            }
            if (share == null || share.signum() < 0) {
                throw new IllegalArgumentException("Shares cannot be negative");
            }
            BigDecimal normalizedShare = normalizeAmount(share);
            shares.put(userId, normalizedShare);
            total = total.add(normalizedShare);
        }
        if (total.compareTo(expenseAmount) != 0) {
            throw new IllegalArgumentException("Member shares must equal the expense total");
        }
        return shares;
    }

    private Map<Integer, BigDecimal> calculateEqualShares(
            BigDecimal amount,
            Set<Integer> participantIds) {
        List<Integer> userIds = participantIds.stream()
                .sorted()
                .toList();
        BigInteger totalCents = amount.movePointRight(2).toBigIntegerExact();
        BigInteger[] quotientAndRemainder =
                totalCents.divideAndRemainder(BigInteger.valueOf(userIds.size()));

        Map<Integer, BigDecimal> shares = new LinkedHashMap<>();
        for (int i = 0; i < userIds.size(); i++) {
            BigInteger cents = quotientAndRemainder[0]
                    .add(i < quotientAndRemainder[1].intValueExact()
                            ? BigInteger.ONE
                            : BigInteger.ZERO);
            shares.put(userIds.get(i), new BigDecimal(cents, 2));
        }
        return shares;
    }

    private BigDecimal normalizeAmount(BigDecimal amount) {
        if (amount == null) {
            throw new IllegalArgumentException("Expense amount is required");
        }
        BigDecimal normalized = amount.setScale(2, RoundingMode.HALF_UP);
        if (normalized.precision() > 19) {
            throw new IllegalArgumentException("Amount exceeds the supported currency range");
        }
        return normalized;
    }

    private List<ExpenseHistoryItem> createHistoryItems(
            List<Expense> expenses,
            Set<Integer> onlyUserIds,
            String knownGroupName) {
        if (expenses.isEmpty()) {
            return List.of();
        }

        List<Integer> expenseIds = expenses.stream()
                .map(Expense::getExpenseId)
                .toList();
        Map<Integer, List<ExpenseSplit>> splitsByExpense =
                expenseSplitRepository.findByExpenseIdIn(expenseIds).stream()
                        .collect(Collectors.groupingBy(ExpenseSplit::getExpenseId));
        Map<Integer, User> usersById = userService.getAllUsers().stream()
                .collect(Collectors.toMap(User::getId, user -> user, (first, ignored) -> first));
        Map<Integer, ExpenseGroup> groupsById = knownGroupName == null
                ? expenseGroupRepository.findAllById(
                                expenses.stream().map(Expense::getGroupId).distinct().toList())
                        .stream()
                        .collect(Collectors.toMap(ExpenseGroup::getGroupId, group -> group))
                : Map.of();

        List<ExpenseHistoryItem> history = new ArrayList<>();
        for (Expense expense : expenses) {
            List<ExpenseSplit> expenseSplits =
                    splitsByExpense.getOrDefault(expense.getExpenseId(), List.of());
            if (!onlyUserIds.isEmpty()
                    && !onlyUserIds.contains(expense.getPaidBy())
                    && expenseSplits.stream().noneMatch(
                            split -> onlyUserIds.contains(split.getUserId()))) {
                continue;
            }
            List<Share> shares = expenseSplits.stream()
                    .sorted(Comparator.comparing(ExpenseSplit::getUserId))
                    .map(split -> new Share(
                            displayName(usersById.get(split.getUserId())),
                            split.getAmountOwed()))
                    .toList();
            User payer = usersById.get(expense.getPaidBy());
            User creator = usersById.get(expense.getCreatedBy());
            ExpenseGroup group = groupsById.get(expense.getGroupId());
            history.add(new ExpenseHistoryItem(
                    expense.getExpenseId(),
                    expense.getGroupId(),
                    knownGroupName != null
                            ? knownGroupName
                            : group == null ? "Unavailable group" : group.getGroupName(),
                    expense.getDescription() == null
                            ? "Unavailable expense"
                            : expense.getDescription(),
                    expense.getAmount(),
                    expense.getCurrency(),
                    expense.getCategory(),
                    expense.getExpenseDate(),
                    expense.getSplitType() == null ? "Legacy / unknown" : expense.getSplitType(),
                    displayName(payer),
                    creator == null || Objects.equals(expense.getCreatedBy(), expense.getPaidBy())
                            ? null
                            : displayName(creator),
                    shares));
        }
        return history;
    }

    private String displayName(User user) {
        if (user == null) {
            return "Former member";
        }
        if (user.getFullName() != null && !user.getFullName().isBlank()) {
            return user.getFullName();
        }
        if (user.getEmail() != null && !user.getEmail().isBlank()) {
            return user.getEmail();
        }
        return "Former member";
    }
}
