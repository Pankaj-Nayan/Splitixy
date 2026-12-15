package com.splitixy.controller;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.GroupBudget;
import com.splitixy.service.GroupBudgetService;
import com.splitixy.service.GroupBudgetSummary;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

class GroupBudgetTemplateTest {

    @Test
    void rendersBudgetFormAndCategoryAllocationRows() {
        WebContext context = context();
        context.setVariable("group", group());
        context.setVariable("groupId", 12);
        context.setVariable("budget", null);
        context.setVariable("budgetId", null);
        context.setVariable("formAction", "/group/12/budgets");
        context.setVariable("nameValue", "");
        context.setVariable("totalAmountValue", "");
        context.setVariable("startDateValue", "");
        context.setVariable("endDateValue", "");
        context.setVariable("descriptionValue", "");
        context.setVariable("categoryRows", List.of(new GroupBudgetController.CategoryRow("", "")));

        String html = engine().process("group-budget-form", context);

        assertTrue(html.contains("Create group budget"));
        assertTrue(html.contains("Category allocations"));
        assertTrue(html.contains("name=\"categoryName\""));
        assertTrue(html.contains("/group/12/budgets"));
    }

    @Test
    void rendersGroupBudgetEmptyState() {
        WebContext context = context();
        context.setVariable("group", group());
        context.setVariable("groupId", 12);
        context.setVariable("budgets", List.of());
        context.setVariable("canManage", true);

        String html = engine().process("group-budgets", context);

        assertTrue(html.contains("No budgets yet"));
        assertTrue(html.contains("Create the first budget"));
    }

    @Test
    void rendersBudgetSummaryAndChartCanvases() {
        ExpenseGroup group = group();
        GroupBudget budget = new GroupBudget();
        budget.setBudgetId(55);
        budget.setGroup(group);
        budget.setBudgetName("Trip budget");
        budget.setTotalAmount(new BigDecimal("1000.00"));
        budget.setStartDate(LocalDate.of(2026, 11, 1));
        budget.setEndDate(LocalDate.of(2026, 11, 30));
        GroupBudgetSummary summary = new GroupBudgetSummary(
                budget,
                new BigDecimal("550.00"),
                new BigDecimal("450.00"),
                new BigDecimal("55.00"),
                new BigDecimal("27.50"),
                "Watch",
                true,
                true,
                List.of(new GroupBudgetSummary.CategoryProgress(
                        "Food", new BigDecimal("500.00"), new BigDecimal("550.00"),
                        new BigDecimal("110.00"))),
                List.of(new GroupBudgetSummary.SpendingPoint(
                        "Food", new BigDecimal("550.00"))),
                List.of(new GroupBudgetSummary.SpendingPoint(
                        "Nov 2026", new BigDecimal("550.00"))),
                List.of());
        WebContext context = context();
        context.setVariable("group", group);
        context.setVariable("groupId", 12);
        context.setVariable("budget", budget);
        context.setVariable("summary", summary);
        context.setVariable("categoryLabels", List.of("Food"));
        context.setVariable("categoryValues", List.of(new BigDecimal("550.00")));
        context.setVariable("trendLabels", List.of("Nov 2026"));
        context.setVariable("trendValues", List.of(new BigDecimal("550.00")));

        String html = engine().process("group-budget-dashboard", context);

        assertTrue(html.contains("Trip budget"));
        assertTrue(html.contains("550.00"));
        assertTrue(html.contains("categoryChart"));
        assertTrue(html.contains("budgetChart"));
        assertTrue(html.contains("trendChart"));
    }

    private WebContext context() {
        MockServletContext servletContext = new MockServletContext();
        JakartaServletWebApplication webApplication =
                JakartaServletWebApplication.buildApplication(servletContext);
        WebContext context = new WebContext(
                webApplication.buildExchange(
                        new MockHttpServletRequest(servletContext),
                        new MockHttpServletResponse()),
                Locale.ROOT);
        context.setVariable("_csrf", Map.of(
                "parameterName", "_csrf", "token", "test-token"));
        return context;
    }

    private TemplateEngine engine() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        TemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        return engine;
    }

    private ExpenseGroup group() {
        ExpenseGroup group = new ExpenseGroup();
        group.setGroupId(12);
        group.setGroupName("Road Trip");
        group.setCreatedBy(1);
        return group;
    }
}
