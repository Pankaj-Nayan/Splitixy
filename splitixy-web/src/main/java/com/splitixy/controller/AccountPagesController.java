package com.splitixy.controller;

import com.splitixy.entity.OAuthAccount;
import com.splitixy.entity.User;
import com.splitixy.repository.OAuthAccountRepository;
import com.splitixy.service.NotificationService;
import com.splitixy.service.UserService;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;
import java.util.Locale;

/** Notifications and Settings pages (Account section of the sidebar). */
@Controller
public class AccountPagesController {

    private final NotificationService notificationService;
    private final UserService userService;
    private final OAuthAccountRepository oauthAccountRepository;
    private final boolean reminderSimulation;

    public AccountPagesController(
            NotificationService notificationService,
            UserService userService,
            OAuthAccountRepository oauthAccountRepository,
            @Value("${splitixy.mail.simulation-mode:true}") boolean reminderSimulation) {
        this.notificationService = notificationService;
        this.userService = userService;
        this.oauthAccountRepository = oauthAccountRepository;
        this.reminderSimulation = reminderSimulation;
    }

    @GetMapping("/notifications")
    public String notifications(HttpSession session, Model model) {
        User user = getSessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        model.addAttribute("notifications", notificationService.forUser(user.getId()));
        return "notifications";
    }

    @GetMapping("/settings")
    public String settings(HttpSession session, Model model) {
        User sessionUser = getSessionUser(session);
        if (sessionUser == null) {
            return "redirect:/login";
        }
        User user = userService.getUserById(sessionUser.getId());
        if (user == null) {
            return "redirect:/login";
        }
        List<String> providers = oauthAccountRepository.findByUserId(user.getId()).stream()
                .map(OAuthAccount::getProvider)
                .map(provider -> provider == null ? "" : provider.toLowerCase(Locale.ROOT))
                .distinct()
                .sorted()
                .toList();
        model.addAttribute("account", user);
        model.addAttribute("hasPassword", user.getPassword() != null && !user.getPassword().isBlank());
        model.addAttribute("providers", providers);
        model.addAttribute("currency", "INR");
        model.addAttribute("reminderSimulation", reminderSimulation);
        return "settings";
    }

    private User getSessionUser(HttpSession session) {
        Object value = session.getAttribute("loggedInUser");
        return value instanceof User user && user.getId() != null ? user : null;
    }
}
