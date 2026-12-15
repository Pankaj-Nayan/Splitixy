package com.splitixy.controller;

import com.splitixy.service.SpendingInsightsDto;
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

class SpendingInsightsTemplateTest {

    @Test
    void rendersSpendingMetricsAndChartData() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        TemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);

        MockServletContext servletContext = new MockServletContext();
        JakartaServletWebApplication webApplication =
                JakartaServletWebApplication.buildApplication(servletContext);
        WebContext context = new WebContext(
                webApplication.buildExchange(
                        new MockHttpServletRequest(servletContext),
                        new MockHttpServletResponse()),
                Locale.ROOT);
        context.setVariable("_csrf", Map.of("parameterName", "_csrf", "token", "test-token"));
        context.setVariable("selectedPeriod", "this-month");
        context.setVariable("startDate", LocalDate.of(2026, 11, 1));
        context.setVariable("endDate", LocalDate.of(2026, 11, 21));
        context.setVariable("analyticsError", null);
        context.setVariable("aiInsights", null);
        context.setVariable("insights", metrics());

        String html = engine.process("spending-insights", context);

        assertTrue(html.contains("Smart Spending Insights"));
        assertTrue(html.contains("Food &amp; Dining"));
        assertTrue(html.contains("categoryChart"));
        assertTrue(html.contains("trendChart"));
        assertTrue(html.contains("500.00"));
    }

    private SpendingInsightsDto metrics() {
        return new SpendingInsightsDto(
                LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 21),
                new BigDecimal("900.00"),
                new BigDecimal("300.00"),
                new BigDecimal("500.00"),
                new BigDecimal("500.00"),
                2,
                "Food & Dining",
                new BigDecimal("10.0"),
                "Your share increased by 10.0%.",
                false,
                "There is not enough history.",
                false,
                false,
                List.of(new SpendingInsightsDto.CategoryMetric(
                        "Food & Dining", new BigDecimal("500.00"), new BigDecimal("100.0"))),
                List.of(new SpendingInsightsDto.MonthlyMetric(
                        "Nov 2026", new BigDecimal("500.00"))),
                List.of(),
                List.of());
    }
}
