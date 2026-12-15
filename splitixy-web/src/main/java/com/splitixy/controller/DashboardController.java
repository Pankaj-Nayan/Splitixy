package com.splitixy.controller;

import com.splitixy.entity.User;
import com.splitixy.service.DashboardService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping("/dashboard")
    public String dashboard(HttpSession session, Model model) {
        Object currentUser = session.getAttribute("loggedInUser");
        if (!(currentUser instanceof User user) || user.getId() == null) {
            return "redirect:/login";
        }
        DashboardService.Dashboard dashboard = dashboardService.build(user.getId());
        model.addAttribute("dashboard", dashboard);
        model.addAttribute("groups", dashboard.groups());
        model.addAttribute("debts", dashboard.debts());
        model.addAttribute("manageableGroupIds", dashboard.manageableGroupIds());
        model.addAttribute("summary", dashboard.summary());
        model.addAttribute("accountingIncomplete", dashboard.accountingIncomplete());
        return "dashboard";
    }
}
