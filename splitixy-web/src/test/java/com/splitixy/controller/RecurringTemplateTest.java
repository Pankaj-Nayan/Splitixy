package com.splitixy.controller;

import com.splitixy.entity.RecurringExpense;
import com.splitixy.entity.RecurringExpenseShare;
import com.splitixy.service.RecurringExpenseService;
import com.splitixy.support.TemplateTestSupport;
import org.junit.jupiter.api.Test;
import org.thymeleaf.context.WebContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecurringTemplateTest {

    @Test
    void listRendersTabsAndRows() {
        RecurringExpenseService.Summary row = summary(RecurringExpense.Status.ACTIVE, true);
        WebContext context = TemplateTestSupport.context();
        context.setVariable("tab", "overdue");
        context.setVariable("tabs", List.of(new RecurringExpenseController.Tab("active", "Active", 1),
                new RecurringExpenseController.Tab("overdue", "Overdue", 1)));
        context.setVariable("items", List.of(row));
        context.setVariable("total", 1);
        context.setVariable("hasGroups", true);

        String html = TemplateTestSupport.engine().process("recurring", context);

        assertTrue(java.util.regex.Pattern.compile("href=\"/recurring\\?tab=overdue\"\\s+aria-current=\"page\"")
                .matcher(html).find());
        assertFalse(java.util.regex.Pattern.compile("href=\"/recurring\\?tab=active\"\\s+aria-current")
                .matcher(html).find());
        assertTrue(html.contains("href=\"/recurring/4\""));
        assertTrue(html.contains("₹1,500.00"));
        assertTrue(html.contains("Overdue"));
        assertTrue(html.contains("href=\"/recurring\""), "sidebar link");
    }

    @Test
    void emptyListOffersToCreateOne() {
        WebContext context = TemplateTestSupport.context();
        context.setVariable("tab", "active");
        context.setVariable("tabs", List.of());
        context.setVariable("items", List.of());
        context.setVariable("total", 0);
        context.setVariable("hasGroups", true);

        String html = TemplateTestSupport.engine().process("recurring", context);

        assertTrue(html.contains("Nothing repeats yet"));
        assertTrue(html.contains("href=\"/recurring/new\""));
    }

    @Test
    void formKeepsTheFieldNamesTheControllerReads() {
        WebContext context = TemplateTestSupport.context();
        context.setVariable("groupOptions", List.of(new RecurringExpenseController.GroupOption(5, "Flat",
                List.of(new RecurringExpenseController.MemberOption(3, "Asha")))));
        context.setVariable("form", new RecurringExpenseController.FormValues(5, "", "", "", 3, "CUSTOM", List.of(),
                Map.of(), "MONTHLY", "1", "2026-12-16", ""));
        context.setVariable("formAction", "/recurring/new");
        context.setVariable("categories", List.of("Utilities"));
        context.setVariable("frequencies", RecurringExpense.Frequency.values());

        String html = TemplateTestSupport.engine().process("recurring-form", context);

        for (String name : List.of("groupId", "description", "amount", "category", "intervalCount", "frequency",
                "startDate", "endDate", "paidBy", "splitType", "participantIds", "share_3", "_csrf")) {
            assertTrue(html.contains("name=\"" + name + "\""), "missing field " + name);
        }
    }

    @Test
    void detailShowsActionsOnlyToManagers() {
        RecurringExpense schedule = new RecurringExpense();
        schedule.setRecurringExpenseId(4);
        schedule.setGroupId(5);
        schedule.setDescription("Rent");
        schedule.setAmount(new BigDecimal("1500.00"));
        schedule.setSplitType("EQUAL");
        schedule.setStatus(RecurringExpense.Status.PAUSED);
        schedule.setPausedBySystem(true);
        schedule.setStatusReason("Ravi has left the group");
        schedule.getShares().add(new RecurringExpenseShare(3, null));
        RecurringExpenseService.Detail detail = new RecurringExpenseService.Detail(schedule,
                summary(RecurringExpense.Status.PAUSED, false),
                List.of(new RecurringExpenseService.ShareRow(3, "Asha", null, true),
                        new RecurringExpenseService.ShareRow(4, "Ravi", null, false)),
                List.of(),
                List.of(new RecurringExpenseService.OccurrenceRow(LocalDate.of(2026, 12, 1), 40,
                        new BigDecimal("1500.00"), "Rent"),
                        new RecurringExpenseService.OccurrenceRow(LocalDate.of(2026, 11, 1), null, null, null)),
                "Asha");
        WebContext context = TemplateTestSupport.context();
        context.setVariable("detail", detail);

        String html = TemplateTestSupport.engine().process("recurring-detail", context);

        assertTrue(html.contains("Ravi has left the group."));
        assertTrue(html.contains("Left the group"));
        assertTrue(html.contains("Expense was deleted"));
        assertFalse(html.contains("/recurring/4/resume"), "viewer must not see actions");
        assertFalse(html.contains("/recurring/4/delete"));
    }

    private RecurringExpenseService.Summary summary(RecurringExpense.Status status, boolean overdue) {
        return new RecurringExpenseService.Summary(4, "Rent", 5, "Flat", new BigDecimal("1500.00"), null, "Asha",
                "Every month on day 1", LocalDate.of(2026, 12, 1), null, status, null, false, overdue, false);
    }
}
