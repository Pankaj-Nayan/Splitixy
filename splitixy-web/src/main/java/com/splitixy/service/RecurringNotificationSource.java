package com.splitixy.service;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Notifications for schedules the system paused and for recurring expenses due soon. */
@Component
public class RecurringNotificationSource implements NotificationService.NotificationSource {

    private final RecurringExpenseService recurringExpenseService;

    public RecurringNotificationSource(RecurringExpenseService recurringExpenseService) {
        this.recurringExpenseService = recurringExpenseService;
    }

    @Override
    public List<NotificationService.Notification> notificationsFor(Integer userId) {
        LocalDate today = LocalDate.now();
        List<NotificationService.Notification> notifications = new ArrayList<>();
        for (RecurringExpenseService.Summary paused : recurringExpenseService.systemPaused(userId, today)) {
            notifications.add(new NotificationService.Notification(
                    NotificationService.Kind.RECURRING,
                    NotificationService.Severity.WARNING,
                    "Recurring expense paused: " + paused.description(),
                    paused.statusReason() + ". Update who pays and shares, then resume it.",
                    paused.amount(),
                    "/recurring/" + paused.id()));
        }
        for (RecurringExpenseService.Summary due : recurringExpenseService.upcoming(userId, today, 2)) {
            String when = due.nextDate().isBefore(today) ? "is overdue (due " + due.nextDate() + ")"
                    : due.nextDate().isEqual(today) ? "is due today"
                    : "is due tomorrow";
            notifications.add(new NotificationService.Notification(
                    NotificationService.Kind.RECURRING,
                    due.overdue() ? NotificationService.Severity.WARNING : NotificationService.Severity.INFO,
                    due.description() + " " + when,
                    "Added automatically to " + due.groupName() + ", paid by " + due.payerName() + ".",
                    due.amount(),
                    "/recurring/" + due.id()));
        }
        return notifications;
    }
}
