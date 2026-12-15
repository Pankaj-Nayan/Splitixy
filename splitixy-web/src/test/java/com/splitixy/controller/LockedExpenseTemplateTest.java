package com.splitixy.controller;

import com.splitixy.service.ExpenseHistoryItem;
import com.splitixy.support.TemplateTestSupport;
import org.junit.jupiter.api.Test;
import org.thymeleaf.context.WebContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LockedExpenseTemplateTest {

    @Test
    void lockedExpensesShowANoteInsteadOfEditAndDelete() {
        WebContext context = TemplateTestSupport.context();
        context.setVariable("history", List.of(item(10, "Novels"), item(11, "Snacks")));
        context.setVariable("groupId", 5);
        context.setVariable("manageableExpenseIds", Set.of(11));
        context.setVariable("lockedExpenseIds", Set.of(10));

        String html = TemplateTestSupport.engine().process("expense-history", context);

        assertFalse(html.contains("/group/5/expense/10/edit"));
        assertFalse(html.contains("/group/5/expense/10/delete"));
        assertTrue(html.contains("/group/5/expense/11/edit"));
        assertTrue(html.contains("/group/5/expense/11/delete"));
        assertTrue(html.contains("Locked: someone in this expense has left the group."));
    }

    private static ExpenseHistoryItem item(int id, String description) {
        return new ExpenseHistoryItem(id, 5, "Book club", description, new BigDecimal("200.00"), "INR",
                "Other", LocalDateTime.of(2026, 12, 16, 0, 0), "EQUAL", "Asha Rao", "Asha Rao", List.of());
    }
}
