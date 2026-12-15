package com.splitixy.controller;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.Trip;
import com.splitixy.entity.TripParticipant;
import com.splitixy.service.BalanceService;
import com.splitixy.service.TripService;
import com.splitixy.support.TemplateTestSupport;
import org.junit.jupiter.api.Test;
import org.thymeleaf.context.WebContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TripTemplateTest {

    @Test
    void tripListShowsEmptyStateAndSections() {
        WebContext context = TemplateTestSupport.context();
        context.setVariable("sections", List.of(
                new TripController.TripSection("ongoing", "Happening now", List.of()),
                new TripController.TripSection("upcoming", "Upcoming", List.of()),
                new TripController.TripSection("past", "Past trips", List.of())));
        context.setVariable("tripCount", 0);
        context.setVariable("hasGroups", true);

        String empty = TemplateTestSupport.engine().process("trips", context);
        assertTrue(empty.contains("No trips planned yet"));
        assertTrue(empty.contains("href=\"/trips/new\""));

        TripService.TripSummary summary = new TripService.TripSummary(7, "Coorg weekend", "Coorg", 4, "Friends",
                LocalDate.of(2027, 1, 10), LocalDate.of(2027, 1, 12), 3, Trip.Status.PLANNED, 2,
                new BigDecimal("9000.00"), new BigDecimal("1250.50"));
        context.setVariable("sections", List.of(
                new TripController.TripSection("upcoming", "Upcoming", List.of(summary))));
        context.setVariable("tripCount", 1);
        String html = TemplateTestSupport.engine().process("trips", context);
        assertTrue(html.contains("href=\"/trips/7\""));
        assertTrue(html.contains("₹1,250.50"));
        assertTrue(html.contains("Planned"));
        assertFalse(html.contains("No trips planned yet"));
    }

    @Test
    void tripFormKeepsFieldNamesTheControllerReads() {
        WebContext context = TemplateTestSupport.context();
        context.setVariable("groupOptions", List.of(new TripController.GroupOption(4, "Friends",
                List.of(new TripController.MemberOption(1, "Asha"), new TripController.MemberOption(2, "Ravi")))));
        context.setVariable("form", new TripController.FormValues(4, "", "", "", "", "", "", List.of(),
                List.of(new TripController.CategoryValue("", ""))));
        context.setVariable("formAction", "/trips/new");
        context.setVariable("categories", List.of("Travel", "Food & Dining"));
        context.setVariable("minExpenses", 5);
        context.setVariable("minDays", 3);

        String html = TemplateTestSupport.engine().process("trip-form", context);

        for (String name : List.of("groupId", "name", "destination", "startDate", "endDate", "totalBudget",
                "notes", "participantIds", "categoryName", "categoryAmount", "_csrf")) {
            assertTrue(html.contains("name=\"" + name + "\""), "missing field " + name);
        }
        assertTrue(html.contains("data-estimate-url=\"/trips/estimate\""));
        assertTrue(html.contains("id=\"tripEstimate\""));
        assertTrue(html.contains("aria-current=\"page\""));
    }

    @Test
    void tripDetailShowsFiguresFromTheServiceAndHidesEditForViewers() {
        Trip trip = new Trip();
        trip.setTripId(7);
        ExpenseGroup group = new ExpenseGroup();
        group.setGroupId(4);
        group.setGroupName("Friends");
        trip.setGroup(group);
        trip.setName("Coorg weekend");
        trip.setDestination("Coorg");
        trip.setStartDate(LocalDate.of(2027, 1, 10));
        trip.setEndDate(LocalDate.of(2027, 1, 12));
        trip.setTotalBudget(new BigDecimal("1000.00"));
        trip.setCreatedBy(1);
        trip.getParticipants().add(new TripParticipant(trip, 1));
        TripService.TripDetail detail = new TripService.TripDetail(trip, Trip.Status.PLANNED, false, false, "Asha",
                new BigDecimal("1200.00"), new BigDecimal("-200.00"), new BigDecimal("120.0"),
                List.of(new TripService.CategoryRow("Travel", new BigDecimal("500.00"), new BigDecimal("700.00"),
                        new BigDecimal("-200.00"), new BigDecimal("140.0"))),
                List.of(new TripService.PersonRow(1, "Asha", true, new BigDecimal("1200.00"),
                        new BigDecimal("600.00"), new BigDecimal("600.00"))),
                List.of(new TripService.TripExpenseRow(3, "Train", "Travel", LocalDate.of(2027, 1, 10),
                        new BigDecimal("1200.00"), "Asha")),
                List.of(new BalanceService.Debt(4, 2, 1, "Ravi", "Asha", "Friends", new BigDecimal("600.00"))),
                null,
                List.of(new TripService.DayPoint(LocalDate.of(2027, 1, 10), new BigDecimal("1200.00"))));
        WebContext context = TemplateTestSupport.context();
        context.setVariable("detail", detail);

        String html = TemplateTestSupport.engine().process("trip-detail", context);

        assertTrue(html.contains("₹1,200.00"));
        assertTrue(html.contains("−₹200.00"));
        assertTrue(html.contains("Over budget"));
        assertTrue(html.contains("Ravi"));
        assertTrue(html.contains("Train"));
        assertTrue(html.contains("tripDailyChart"));
        assertFalse(html.contains("/trips/7/edit"));
        assertFalse(html.contains("/trips/7/delete"));
        assertFalse(html.contains("expense/add?tripId"));
        assertTrue(html.contains("You can view this trip"));
    }
}
