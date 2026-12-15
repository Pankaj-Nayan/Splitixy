package com.splitixy.service;

import com.splitixy.entity.BudgetAlert;
import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.GroupBudget;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Builds the signed-in user's notifications from real data only:
 * budget alerts of active budgets, unsettled balances and groups whose
 * accounting needs review. Nothing is stored; the list is computed on request.
 */
@Service
public class NotificationService {

    private final ExpenseGroupService expenseGroupService;
    private final BalanceService balanceService;
    private final GroupBudgetService groupBudgetService;
    private final ObjectProvider<NotificationSource> extraSources;

    public NotificationService(
            ExpenseGroupService expenseGroupService,
            BalanceService balanceService,
            GroupBudgetService groupBudgetService,
            ObjectProvider<NotificationSource> extraSources) {
        this.expenseGroupService = expenseGroupService;
        this.balanceService = balanceService;
        this.groupBudgetService = groupBudgetService;
        this.extraSources = extraSources;
    }

    public List<Notification> forUser(Integer userId) {
        List<Notification> notifications = new ArrayList<>();
        LocalDate today = LocalDate.now();
        for (ExpenseGroup group : expenseGroupService.getMyGroups(userId)) {
            addBalanceNotifications(notifications, group, userId);
            addBudgetNotifications(notifications, group, userId, today);
        }
        for (NotificationSource source : extraSources.orderedStream().toList()) {
            notifications.addAll(source.notificationsFor(userId));
        }
        notifications.sort(Comparator
                .comparing((Notification notification) -> notification.severity().rank())
                .thenComparing(Notification::title));
        return notifications;
    }

    private void addBalanceNotifications(
            List<Notification> notifications, ExpenseGroup group, Integer userId) {
        String href = "/group/" + group.getGroupId();
        try {
            for (BalanceService.Debt debt : balanceService.calculateDebts(group.getGroupId())) {
                if (userId.equals(debt.getDebtorId())) {
                    notifications.add(new Notification(
                            Kind.BALANCE, Severity.WARNING,
                            "You owe " + debt.getCreditor(),
                            "Unsettled balance in " + group.getGroupName() + ".",
                            debt.getAmount(), href));
                } else if (userId.equals(debt.getCreditorId())) {
                    notifications.add(new Notification(
                            Kind.BALANCE, Severity.INFO,
                            debt.getDebtor() + " owes you",
                            "Unsettled balance in " + group.getGroupName() + ".",
                            debt.getAmount(), href));
                }
            }
        } catch (BalanceService.IncompleteExpenseDataException exception) {
            notifications.add(new Notification(
                    Kind.ACCOUNTING, Severity.DANGER,
                    "Balances in " + group.getGroupName() + " need review",
                    "A stored expense is incomplete, so balances for this group cannot be shown.",
                    null, href));
        }
    }

    private void addBudgetNotifications(
            List<Notification> notifications, ExpenseGroup group, Integer userId, LocalDate today) {
        List<GroupBudget> budgets;
        try {
            budgets = groupBudgetService.getBudgets(group.getGroupId(), userId);
        } catch (IllegalArgumentException exception) {
            return;
        }
        for (GroupBudget budget : budgets) {
            if (today.isBefore(budget.getStartDate()) || today.isAfter(budget.getEndDate())) {
                continue;
            }
            GroupBudgetSummary summary;
            try {
                summary = groupBudgetService.getSummary(
                        group.getGroupId(), budget.getBudgetId(), userId);
            } catch (IllegalArgumentException exception) {
                continue;
            }
            int threshold = summary.activeAlerts().stream()
                    .mapToInt(BudgetAlert::getThresholdPercent)
                    .max()
                    .orElse(0);
            if (threshold == 0) {
                continue;
            }
            notifications.add(new Notification(
                    Kind.BUDGET,
                    threshold >= 100 ? Severity.DANGER : threshold >= 90 ? Severity.WARNING : Severity.INFO,
                    budget.getBudgetName() + " has reached " + threshold + "%",
                    group.getGroupName() + " · " + summary.percentConsumed().stripTrailingZeros().toPlainString()
                            + "% of the budget used.",
                    summary.spent(),
                    "/group/" + group.getGroupId() + "/budgets/" + budget.getBudgetId()));
        }
    }

    /** Lets later features (e.g. recurring expenses) contribute notifications. */
    public interface NotificationSource {
        List<Notification> notificationsFor(Integer userId);
    }

    public enum Kind { BALANCE, BUDGET, ACCOUNTING, RECURRING, GROUP }

    public enum Severity {
        DANGER(0), WARNING(1), INFO(2);

        private final int rank;

        Severity(int rank) {
            this.rank = rank;
        }

        public int rank() {
            return rank;
        }
    }

    public record Notification(
            Kind kind,
            Severity severity,
            String title,
            String detail,
            BigDecimal amount,
            String href) {
    }
}
