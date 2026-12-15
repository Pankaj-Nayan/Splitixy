package com.splitixy.controller;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.User;
import com.splitixy.service.NotificationService;
import com.splitixy.support.TemplateTestSupport;
import org.junit.jupiter.api.Test;
import org.thymeleaf.context.WebContext;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppShellTemplateTest {

    @Test
    void sidebarLinksToRealRoutesAndMarksOnlyTheActivePage() {
        WebContext context = TemplateTestSupport.context();
        context.setVariable("notifications", List.of());

        String html = TemplateTestSupport.engine().process("notifications", context);

        for (String href : List.of("/dashboard", "/my-groups", "/history", "/budgets",
                "/spending-insights", "/payment-history", "/expense-assistant",
                "/receipt-scanner", "/spending-insights?view=ai", "/notifications", "/trips",
                "/profile", "/settings")) {
            assertTrue(html.contains("href=\"" + href + "\""), "missing sidebar link " + href);
        }
        Matcher current = Pattern.compile("aria-current=\"page\"").matcher(html);
        int count = 0;
        while (current.find()) {
            count++;
        }
        assertEquals(1, count);
        assertTrue(Pattern.compile("href=\"/notifications\"[^>]*aria-current=\"page\"").matcher(html).find());
        assertTrue(html.contains("aria-controls=\"app-sidebar\""));
        assertTrue(html.contains("Nothing needs you"));
    }

    @Test
    void notificationsListShowsSeverityAndAmount() {
        WebContext context = TemplateTestSupport.context();
        context.setVariable("notifications", List.of(new NotificationService.Notification(
                NotificationService.Kind.BALANCE, NotificationService.Severity.WARNING,
                "You owe Ravi", "Unsettled balance in Goa.", new BigDecimal("1250.50"), "/group/4")));

        String html = TemplateTestSupport.engine().process("notifications", context);

        assertTrue(html.contains("You owe Ravi"));
        assertTrue(html.contains("1,250.50"));
        assertTrue(html.contains("href=\"/group/4\""));
        assertFalse(html.contains("Nothing needs you"));
    }

    @Test
    void groupPickerLinksEachGroupToTheRequestedFeature() {
        WebContext context = TemplateTestSupport.context();
        ExpenseGroup group = new ExpenseGroup();
        group.setGroupId(9);
        group.setGroupName("Flat");
        context.setVariable("groups", List.of(group));
        context.setVariable("targetSuffix", "/expense/assistant");
        context.setVariable("navActive", "assistant");
        context.setVariable("pageTitle", "AI Expense Assistant");
        context.setVariable("pageSubtitle", "Choose the group.");

        String html = TemplateTestSupport.engine().process("choose-group", context);

        assertTrue(html.contains("href=\"/group/9/expense/assistant\""));
        assertTrue(Pattern.compile("href=\"/expense-assistant\"[^>]*aria-current=\"page\"").matcher(html).find());
    }

    @Test
    void settingsShowsOnlyRealInformation() {
        WebContext context = TemplateTestSupport.context();
        User user = new User();
        user.setFullName("Asha");
        user.setEmail("asha@example.com");
        context.setVariable("account", user);
        context.setVariable("hasPassword", true);
        context.setVariable("providers", List.of("github"));
        context.setVariable("currency", "INR");
        context.setVariable("reminderSimulation", true);

        String html = TemplateTestSupport.engine().process("settings", context);

        assertTrue(html.contains("asha@example.com"));
        assertTrue(html.contains("GitHub"));
        assertTrue(html.contains("Simulated"));
        assertFalse(html.contains("type=\"checkbox\""));
    }
}
