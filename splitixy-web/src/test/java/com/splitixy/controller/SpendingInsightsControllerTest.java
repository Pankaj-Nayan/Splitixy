package com.splitixy.controller;

import com.splitixy.entity.User;
import com.splitixy.service.AiSpendingInsightsService;
import com.splitixy.service.SpendingAnalyticsService;
import com.splitixy.service.SpendingInsightsDto;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class SpendingInsightsControllerTest {

    @Test
    void unauthenticatedUsersCannotOpenPersonalAnalytics() {
        SpendingAnalyticsService analytics = mock(SpendingAnalyticsService.class);
        AiSpendingInsightsService ai = mock(AiSpendingInsightsService.class);
        SpendingInsightsController controller = new SpendingInsightsController(analytics, ai);
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute("loggedInUser")).thenReturn(null);

        assertEquals("redirect:/login",
                controller.page("this-month", null, null, session, new ExtendedModelMap()));
        verifyNoInteractions(analytics, ai);
    }

    @Test
    void pageLoadsMetricsForTheAuthenticatedSessionUser() {
        SpendingAnalyticsService analytics = mock(SpendingAnalyticsService.class);
        AiSpendingInsightsService ai = mock(AiSpendingInsightsService.class);
        SpendingInsightsController controller = new SpendingInsightsController(analytics, ai);
        User user = new User();
        user.setId(8);
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute("loggedInUser")).thenReturn(user);
        when(analytics.analyze(eq(8), any(LocalDate.class), any(LocalDate.class),
                eq("this-month"))).thenReturn(emptyMetrics());

        ExtendedModelMap model = new ExtendedModelMap();

        assertEquals("spending-insights",
                controller.page("this-month", null, null, session, model));
        verify(analytics).analyze(eq(8), any(LocalDate.class), any(LocalDate.class),
                eq("this-month"));
        verifyNoInteractions(ai);
    }

    @Test
    void invalidCustomRangesRenderAnErrorWithoutRunningAnalytics() {
        SpendingAnalyticsService analytics = mock(SpendingAnalyticsService.class);
        AiSpendingInsightsService ai = mock(AiSpendingInsightsService.class);
        SpendingInsightsController controller = new SpendingInsightsController(analytics, ai);
        User user = new User();
        user.setId(8);
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute("loggedInUser")).thenReturn(user);
        doThrow(new IllegalArgumentException("Choose a valid date range."))
                .when(analytics).analyze(eq(8), any(LocalDate.class), any(LocalDate.class),
                        eq("custom"));
        ExtendedModelMap model = new ExtendedModelMap();

        assertEquals("spending-insights",
                controller.page("custom", "2026-11-20", "2026-11-01", session, model));
        assertEquals("Choose a valid date range.", model.get("analyticsError"));
        verify(analytics).analyze(eq(8), any(LocalDate.class), any(LocalDate.class), eq("custom"));
        verifyNoInteractions(ai);
    }

    private SpendingInsightsDto emptyMetrics() {
        return new SpendingInsightsDto(
                LocalDate.now().withDayOfMonth(1), LocalDate.now(),
                java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO,
                java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, 0,
                null, null, "No spending was recorded.",
                false, "Insufficient history.", false, false,
                List.of(), List.of(), List.of(), List.of());
    }
}
