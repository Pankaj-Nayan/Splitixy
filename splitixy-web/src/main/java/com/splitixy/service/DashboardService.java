package com.splitixy.service;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.GroupBudget;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Aggregates the dashboard from the existing services. Every figure is computed
 * server-side by BalanceService, ExpenseService, GroupBudgetService and
 * SpendingAnalyticsService; the template only formats values.
 */
@Service
public class DashboardService {

    static final int RECENT_EXPENSES = 6;
    static final int TREND_MONTHS = 6;

    private final ExpenseGroupService expenseGroupService;
    private final BalanceService balanceService;
    private final ExpenseService expenseService;
    private final GroupBudgetService groupBudgetService;
    private final SpendingAnalyticsService spendingAnalyticsService;

    private final RecurringExpenseService recurringExpenseService;

    public DashboardService(
            ExpenseGroupService expenseGroupService,
            BalanceService balanceService,
            ExpenseService expenseService,
            GroupBudgetService groupBudgetService,
            SpendingAnalyticsService spendingAnalyticsService,
            RecurringExpenseService recurringExpenseService) {
        this.recurringExpenseService = recurringExpenseService;
        this.expenseGroupService = expenseGroupService;
        this.balanceService = balanceService;
        this.expenseService = expenseService;
        this.groupBudgetService = groupBudgetService;
        this.spendingAnalyticsService = spendingAnalyticsService;
    }

    public Dashboard build(Integer userId) {
        List<ExpenseGroup> groups = expenseGroupService.getMyGroups(userId);
        List<BalanceService.Debt> debts = new ArrayList<>();
        Set<Integer> manageableGroupIds = new HashSet<>();
        boolean accountingIncomplete = false;
        for (ExpenseGroup group : groups) {
            if (userId.equals(group.getCreatedBy())) {
                manageableGroupIds.add(group.getGroupId());
            }
            try {
                for (BalanceService.Debt debt : balanceService.calculateDebts(group.getGroupId())) {
                    if (userId.equals(debt.getDebtorId()) || userId.equals(debt.getCreditorId())) {
                        debts.add(debt);
                    }
                }
            } catch (BalanceService.IncompleteExpenseDataException exception) {
                accountingIncomplete = true;
            }
        }

        List<ExpenseHistoryItem> history = expenseService.getPersonalHistory(userId);
        return new Dashboard(
                balanceService.calculatePersonalSummary(userId),
                groups,
                debts,
                manageableGroupIds,
                accountingIncomplete,
                history.stream().limit(RECENT_EXPENSES).toList(),
                groupActivity(groups, history),
                currentBudgets(groups, userId),
                spendingTrend(userId),
                recurringExpenseService.upcoming(userId, LocalDate.now(), RecurringExpenseService.UPCOMING_DAYS)
                        .stream().limit(5).toList());
    }

    private List<GroupActivity> groupActivity(
            List<ExpenseGroup> groups, List<ExpenseHistoryItem> history) {
        Map<Integer, GroupActivity> byGroup = new LinkedHashMap<>();
        for (ExpenseHistoryItem item : history) {
            byGroup.compute(item.getGroupId(), (id, activity) -> activity == null
                    ? new GroupActivity(id, item.getGroupName(), item.getDescription(),
                            item.getPayerName(), item.getExpenseDate(), 1)
                    : activity.withOneMore());
        }
        for (ExpenseGroup group : groups) {
            byGroup.putIfAbsent(group.getGroupId(), new GroupActivity(
                    group.getGroupId(), group.getGroupName(), null, null, null, 0));
        }
        return byGroup.values().stream()
                .sorted(Comparator.comparing(GroupActivity::lastExpenseAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(5)
                .toList();
    }

    private List<GroupBudgetSummary> currentBudgets(List<ExpenseGroup> groups, Integer userId) {
        LocalDate today = LocalDate.now();
        List<GroupBudgetSummary> summaries = new ArrayList<>();
        for (ExpenseGroup group : groups) {
            try {
                for (GroupBudget budget : groupBudgetService.getBudgets(group.getGroupId(), userId)) {
                    if (!today.isBefore(budget.getStartDate()) && !today.isAfter(budget.getEndDate())) {
                        summaries.add(groupBudgetService.getSummary(
                                group.getGroupId(), budget.getBudgetId(), userId));
                    }
                }
            } catch (IllegalArgumentException exception) {
                // The user left the group between queries; skip it.
            }
        }
        summaries.sort(Comparator.comparing(GroupBudgetSummary::percentConsumed).reversed());
        return summaries.stream().limit(4).toList();
    }

    private List<SpendingInsightsDto.MonthlyMetric> spendingTrend(Integer userId) {
        LocalDate today = LocalDate.now();
        LocalDate start = today.withDayOfMonth(1).minusMonths(TREND_MONTHS - 1L);
        try {
            SpendingInsightsDto insights =
                    spendingAnalyticsService.analyze(userId, start, today, "last-6-months");
            return insights == null || insights.getMonthlyTrends() == null
                    ? List.of()
                    : insights.getMonthlyTrends();
        } catch (IllegalArgumentException exception) {
            return List.of();
        }
    }

    public record Dashboard(
            BalanceService.PersonalSummary summary,
            List<ExpenseGroup> groups,
            List<BalanceService.Debt> debts,
            Set<Integer> manageableGroupIds,
            boolean accountingIncomplete,
            List<ExpenseHistoryItem> recentExpenses,
            List<GroupActivity> groupActivity,
            List<GroupBudgetSummary> budgets,
            List<SpendingInsightsDto.MonthlyMetric> spendingTrend,
            List<RecurringExpenseService.Summary> upcomingRecurring) {
    }

    public record GroupActivity(
            Integer groupId,
            String groupName,
            String lastDescription,
            String lastPayer,
            LocalDateTime lastExpenseAt,
            int expenseCount) {

        GroupActivity withOneMore() {
            return new GroupActivity(groupId, groupName, lastDescription, lastPayer,
                    lastExpenseAt, expenseCount + 1);
        }
    }
}
