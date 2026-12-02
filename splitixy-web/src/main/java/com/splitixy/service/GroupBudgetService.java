package com.splitixy.service;

import com.splitixy.entity.BudgetAlert;
import com.splitixy.entity.BudgetCategory;
import com.splitixy.entity.Expense;
import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.GroupBudget;
import com.splitixy.entity.GroupMemberId;
import com.splitixy.repository.BudgetAlertRepository;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.ExpenseRepository;
import com.splitixy.repository.GroupBudgetRepository;
import com.splitixy.repository.GroupMemberRepository;
import com.splitixy.service.GroupBudgetSummary.CategoryProgress;
import com.splitixy.service.GroupBudgetSummary.SpendingPoint;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Service
public class GroupBudgetService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final List<Integer> ALERT_THRESHOLDS = List.of(50, 75, 90, 100);
    private static final String OTHER_CATEGORY = "Unallocated / Other";
    private static final DateTimeFormatter DAY_LABEL = DateTimeFormatter.ofPattern("dd MMM");
    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("MMM yyyy");

    private final GroupBudgetRepository budgetRepository;
    private final ExpenseGroupRepository groupRepository;
    private final GroupMemberRepository memberRepository;
    private final ExpenseRepository expenseRepository;
    private final BudgetAlertRepository alertRepository;

    public GroupBudgetService(
            GroupBudgetRepository budgetRepository,
            ExpenseGroupRepository groupRepository,
            GroupMemberRepository memberRepository,
            ExpenseRepository expenseRepository,
            BudgetAlertRepository alertRepository) {
        this.budgetRepository = budgetRepository;
        this.groupRepository = groupRepository;
        this.memberRepository = memberRepository;
        this.expenseRepository = expenseRepository;
        this.alertRepository = alertRepository;
    }

    @Transactional(readOnly = true)
    public List<GroupBudget> getBudgets(Integer groupId, Integer userId) {
        requireMember(groupId, userId);
        return budgetRepository.findByGroup_GroupIdOrderByStartDateDescBudgetIdDesc(groupId);
    }

    @Transactional
    public GroupBudget createBudget(Integer groupId, Integer userId, BudgetInput input) {
        ExpenseGroup group = requireGroupForUpdate(groupId, userId);
        requireCreator(group, userId);
        ValidatedInput validated = validateInput(input);
        ensureNoOverlap(groupId, validated.startDate(), validated.endDate(), null);

        GroupBudget budget = new GroupBudget();
        budget.setGroup(group);
        budget.setCreatedBy(userId);
        apply(budget, validated);
        return budgetRepository.save(budget);
    }

    @Transactional
    public GroupBudget updateBudget(
            Integer groupId,
            Integer budgetId,
            Integer userId,
            BudgetInput input) {
        ExpenseGroup group = requireGroupForUpdate(groupId, userId);
        requireCreator(group, userId);
        GroupBudget budget = budgetRepository.findForUpdate(budgetId, groupId)
                .orElseThrow(() -> new IllegalArgumentException("Budget not found"));
        ValidatedInput validated = validateInput(input);
        ensureNoOverlap(groupId, validated.startDate(), validated.endDate(), budgetId);
        apply(budget, validated);
        return budgetRepository.save(budget);
    }

    @Transactional
    public void deleteBudget(Integer groupId, Integer budgetId, Integer userId) {
        ExpenseGroup group = requireGroupForUpdate(groupId, userId);
        requireCreator(group, userId);
        GroupBudget budget = budgetRepository.findForUpdate(budgetId, groupId)
                .orElseThrow(() -> new IllegalArgumentException("Budget not found"));
        alertRepository.deleteByBudget_BudgetId(budgetId);
        budgetRepository.delete(budget);
    }

    @Transactional
    public GroupBudget getBudget(Integer groupId, Integer budgetId, Integer userId) {
        requireMember(groupId, userId);
        return budgetRepository.findForUpdate(budgetId, groupId)
                .orElseThrow(() -> new IllegalArgumentException("Budget not found"));
    }

    @Transactional
    public GroupBudgetSummary getSummary(Integer groupId, Integer budgetId, Integer userId) {
        requireMember(groupId, userId);
        GroupBudget budget = budgetRepository.findForUpdate(budgetId, groupId)
                .orElseThrow(() -> new IllegalArgumentException("Budget not found"));
        BigDecimal totalBudget = budget.getTotalAmount();
        List<Expense> expenses = expenseRepository
                .findByGroupIdAndExpenseDateGreaterThanEqualAndExpenseDateLessThan(
                        groupId,
                        budget.getStartDate().atStartOfDay(),
                        budget.getEndDate().plusDays(1).atStartOfDay());

        BigDecimal spent = expenses.stream()
                .map(Expense::getAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal remaining = totalBudget.subtract(spent).setScale(2, RoundingMode.HALF_UP);
        BigDecimal percent = spent.multiply(HUNDRED)
                .divide(totalBudget, 2, RoundingMode.HALF_UP);
        LocalDate today = LocalDate.now();
        BigDecimal average = calculateDailyAverage(spent, budget, today);
        List<CategoryProgress> categories = categoryProgress(budget, expenses);
        List<SpendingPoint> categorySpending = categorySpending(expenses);
        List<SpendingPoint> spendingTrend = spendingTrend(expenses, budget);
        List<BudgetAlert> activeAlerts = reconcileAlerts(budget, spent, totalBudget);

        return new GroupBudgetSummary(
                budget,
                spent,
                remaining,
                percent,
                average,
                status(spent, totalBudget, budget, today),
                Objects.equals(budget.getCreatedBy(), userId),
                !expenses.isEmpty(),
                categories,
                categorySpending,
                spendingTrend,
                activeAlerts);
    }

    private ExpenseGroup requireGroupForUpdate(Integer groupId, Integer userId) {
        ExpenseGroup group = groupRepository.findByIdForUpdate(groupId)
                .orElseThrow(() -> new IllegalArgumentException("Group not found"));
        if (!memberRepository.existsById(
                new GroupMemberId(groupId, userId))) {
            throw new IllegalArgumentException("You are not a member of this group");
        }
        return group;
    }

    private ExpenseGroup requireMember(Integer groupId, Integer userId) {
        ExpenseGroup group = groupRepository.findById(groupId)
                .orElseThrow(() -> new IllegalArgumentException("Group not found"));
        if (!memberRepository.existsById(
                new GroupMemberId(groupId, userId))) {
            throw new IllegalArgumentException("You are not a member of this group");
        }
        return group;
    }

    private void requireCreator(ExpenseGroup group, Integer userId) {
        if (!Objects.equals(group.getCreatedBy(), userId)) {
            throw new IllegalArgumentException("Only the group creator can manage budgets");
        }
    }

    private void ensureNoOverlap(
            Integer groupId,
            LocalDate startDate,
            LocalDate endDate,
            Integer excludedBudgetId) {
        if (budgetRepository.existsOverlappingBudget(
                groupId, startDate, endDate, excludedBudgetId)) {
            throw new IllegalArgumentException(
                    "This budget overlaps another budget period for the group");
        }
    }

    private ValidatedInput validateInput(BudgetInput input) {
        if (input == null || input.name() == null || input.name().isBlank()) {
            throw new IllegalArgumentException("Budget name is required");
        }
        String name = input.name().trim();
        if (name.length() > 100) {
            throw new IllegalArgumentException("Budget name must be at most 100 characters");
        }
        if (input.startDate() == null || input.endDate() == null
                || !input.endDate().isAfter(input.startDate())) {
            throw new IllegalArgumentException("End date must be after the start date");
        }
        BigDecimal total = normalizeMoney(input.totalAmount(), "Total budget");
        if (total.signum() <= 0) {
            throw new IllegalArgumentException("Total budget must be greater than zero");
        }
        if (input.description() != null && input.description().length() > 1000) {
            throw new IllegalArgumentException("Description must be at most 1000 characters");
        }

        List<CategoryInput> categories = input.categories() == null
                ? List.of()
                : input.categories();
        Map<String, CategoryInput> uniqueCategories = new LinkedHashMap<>();
        BigDecimal allocated = BigDecimal.ZERO;
        for (CategoryInput category : categories) {
            if (category == null || category.name() == null || category.name().isBlank()) {
                if (category != null && category.amount() != null
                        && category.amount().signum() != 0) {
                    throw new IllegalArgumentException(
                            "Enter a category name for each allocation");
                }
                continue;
            }
            String categoryName = category.name().trim();
            if (categoryName.length() > 64) {
                throw new IllegalArgumentException(
                        "Category names must be at most 64 characters");
            }
            if (category.amount() == null) {
                throw new IllegalArgumentException("Category allocation amount is required");
            }
            if (category.amount().signum() < 0) {
                throw new IllegalArgumentException("Category allocations cannot be negative");
            }
            BigDecimal categoryAmount = normalizeMoney(
                    category.amount(), "Category allocation");
            if (categoryAmount.signum() < 0) {
                throw new IllegalArgumentException("Category allocations cannot be negative");
            }
            String key = categoryKey(categoryName);
            if (uniqueCategories.putIfAbsent(
                    key, new CategoryInput(categoryName, categoryAmount)) != null) {
                throw new IllegalArgumentException("Category names must be unique");
            }
            allocated = allocated.add(categoryAmount);
        }
        if (allocated.compareTo(total) > 0) {
            throw new IllegalArgumentException(
                    "Category allocations cannot exceed the total budget");
        }
        return new ValidatedInput(
                name,
                total,
                input.startDate(),
                input.endDate(),
                input.description() == null || input.description().isBlank()
                        ? null
                        : input.description().trim(),
                List.copyOf(uniqueCategories.values()));
    }

    private BigDecimal normalizeMoney(BigDecimal amount, String label) {
        if (amount == null) {
            throw new IllegalArgumentException(label + " amount is required");
        }
        BigDecimal normalized = amount.setScale(2, RoundingMode.HALF_UP);
        if (normalized.precision() > 19) {
            throw new IllegalArgumentException(label + " exceeds the supported range");
        }
        return normalized;
    }

    private void apply(GroupBudget budget, ValidatedInput input) {
        budget.setBudgetName(input.name());
        budget.setTotalAmount(input.totalAmount());
        budget.setStartDate(input.startDate());
        budget.setEndDate(input.endDate());
        budget.setDescription(input.description());
        List<BudgetCategory> categories = input.categories().stream()
                .map(allocation -> {
                    BudgetCategory category = new BudgetCategory();
                    category.setCategoryName(allocation.name());
                    category.setAllocatedAmount(allocation.amount());
                    category.setBudget(budget);
                    return category;
                })
                .toList();
        budget.replaceCategories(categories);
    }

    private BigDecimal calculateDailyAverage(
            BigDecimal spent,
            GroupBudget budget,
            LocalDate today) {
        if (today.isBefore(budget.getStartDate())) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        LocalDate effectiveEnd = today.isAfter(budget.getEndDate())
                ? budget.getEndDate()
                : today;
        long days = ChronoUnit.DAYS.between(budget.getStartDate(), effectiveEnd) + 1;
        return spent.divide(BigDecimal.valueOf(Math.max(days, 1)), 2, RoundingMode.HALF_UP);
    }

    private List<CategoryProgress> categoryProgress(
            GroupBudget budget,
            List<Expense> expenses) {
        Map<String, BigDecimal> spending = new HashMap<>();
        for (Expense expense : expenses) {
            if (expense.getAmount() != null) {
                String key = expense.getCategory() == null || expense.getCategory().isBlank()
                        ? null
                        : categoryKey(expense.getCategory());
                if (key != null) {
                    spending.merge(key, expense.getAmount(), BigDecimal::add);
                }
            }
        }
        List<CategoryProgress> result = new ArrayList<>();
        for (BudgetCategory category : budget.getCategories()) {
            BigDecimal categorySpent = spending.remove(
                    categoryKey(category.getCategoryName()));
            if (categorySpent == null) {
                categorySpent = BigDecimal.ZERO;
            }
            result.add(new CategoryProgress(
                    category.getCategoryName(),
                    category.getAllocatedAmount(),
                    money(categorySpent),
                    percentage(categorySpent, category.getAllocatedAmount())));
        }
        BigDecimal unmatched = spending.values().stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal uncategorized = expenses.stream()
                .filter(expense -> expense.getCategory() == null
                        || expense.getCategory().isBlank())
                .map(Expense::getAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        unmatched = unmatched.add(uncategorized);
        BigDecimal allocated = budget.getCategories().stream()
                .map(BudgetCategory::getAllocatedAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal unallocatedBudget = budget.getTotalAmount().subtract(allocated);
        if (unallocatedBudget.signum() > 0 || unmatched.signum() > 0) {
            result.add(new CategoryProgress(
                    OTHER_CATEGORY,
                    money(unallocatedBudget),
                    money(unmatched),
                    percentage(unmatched, unallocatedBudget)));
        }
        return List.copyOf(result);
    }

    private List<SpendingPoint> categorySpending(List<Expense> expenses) {
        Map<String, BigDecimal> totals = new LinkedHashMap<>();
        for (Expense expense : expenses) {
            if (expense.getAmount() == null) {
                continue;
            }
            String name = expense.getCategory() == null || expense.getCategory().isBlank()
                    ? OTHER_CATEGORY
                    : expense.getCategory().trim();
            totals.merge(name, expense.getAmount(), BigDecimal::add);
        }
        return totals.entrySet().stream()
                .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed())
                .map(entry -> new SpendingPoint(entry.getKey(), money(entry.getValue())))
                .toList();
    }

    private List<SpendingPoint> spendingTrend(List<Expense> expenses, GroupBudget budget) {
        boolean daily = ChronoUnit.DAYS.between(
                budget.getStartDate(), budget.getEndDate()) <= 62;
        Map<String, BigDecimal> totals = new LinkedHashMap<>();
        for (Expense expense : expenses) {
            if (expense.getExpenseDate() == null || expense.getAmount() == null) {
                continue;
            }
            LocalDate date = expense.getExpenseDate().toLocalDate();
            String key = daily
                    ? date.toString()
                    : YearMonth.from(date).toString();
            totals.merge(key, expense.getAmount(), BigDecimal::add);
        }

        LocalDate cursor = daily
                ? budget.getStartDate()
                : budget.getStartDate().withDayOfMonth(1);
        LocalDate last = daily
                ? budget.getEndDate()
                : budget.getEndDate().withDayOfMonth(1);
        List<SpendingPoint> points = new ArrayList<>();
        while (!cursor.isAfter(last)) {
            String key = daily
                    ? cursor.toString()
                    : YearMonth.from(cursor).toString();
            String label = daily
                    ? cursor.format(DAY_LABEL)
                    : cursor.format(MONTH_LABEL);
            points.add(new SpendingPoint(
                    label,
                    money(totals.getOrDefault(key, BigDecimal.ZERO))));
            cursor = daily ? cursor.plusDays(1) : cursor.plusMonths(1);
        }
        return List.copyOf(points);
    }

    private List<BudgetAlert> reconcileAlerts(
            GroupBudget budget,
            BigDecimal spent,
            BigDecimal total) {
        List<BudgetAlert> active = new ArrayList<>();
        for (Integer threshold : ALERT_THRESHOLDS) {
            boolean reached = spent.multiply(HUNDRED)
                    .compareTo(total.multiply(BigDecimal.valueOf(threshold))) >= 0;
            BudgetAlert alert = alertRepository
                    .findByBudget_BudgetIdAndThresholdPercent(
                            budget.getBudgetId(), threshold)
                    .orElse(null);
            if (alert == null && !reached) {
                continue;
            }
            if (alert == null) {
                alert = new BudgetAlert();
                alert.setBudget(budget);
                alert.setThresholdPercent(threshold);
            }
            boolean changed = alert.getBudgetAlertId() == null || alert.isActive() != reached;
            if (reached && !alert.isActive()) {
                alert.setLastTriggeredAt(LocalDateTime.now());
            }
            alert.setActive(reached);
            if (changed) {
                alertRepository.save(alert);
            }
            if (reached) {
                active.add(alert);
            }
        }
        return List.copyOf(active);
    }

    private String status(
            BigDecimal spent,
            BigDecimal total,
            GroupBudget budget,
            LocalDate today) {
        if (spent.compareTo(total) > 0) {
            return "Exceeded";
        }
        if (spent.compareTo(total) == 0) {
            return "Fully used";
        }
        if (today.isBefore(budget.getStartDate())) {
            return "Upcoming";
        }
        if (today.isAfter(budget.getEndDate())) {
            return "Ended";
        }
        if (atLeastThreshold(spent, total, 90)) {
            return "Critical";
        }
        if (atLeastThreshold(spent, total, 75)) {
            return "High usage";
        }
        if (atLeastThreshold(spent, total, 50)) {
            return "Watch";
        }
        return "On track";
    }

    private boolean atLeastThreshold(BigDecimal spent, BigDecimal total, int threshold) {
        return spent.multiply(HUNDRED)
                .compareTo(total.multiply(BigDecimal.valueOf(threshold))) >= 0;
    }

    private BigDecimal percentage(BigDecimal amount, BigDecimal total) {
        if (total == null || total.signum() <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return amount.multiply(HUNDRED).divide(total, 2, RoundingMode.HALF_UP);
    }

    private BigDecimal money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_UP);
    }

    private String categoryKey(String category) {
        return category.trim().toLowerCase(Locale.ROOT);
    }

    public record BudgetInput(
            String name,
            BigDecimal totalAmount,
            LocalDate startDate,
            LocalDate endDate,
            String description,
            List<CategoryInput> categories) {
    }

    public record CategoryInput(String name, BigDecimal amount) {
    }

    private record ValidatedInput(
            String name,
            BigDecimal totalAmount,
            LocalDate startDate,
            LocalDate endDate,
            String description,
            List<CategoryInput> categories) {
    }
}
