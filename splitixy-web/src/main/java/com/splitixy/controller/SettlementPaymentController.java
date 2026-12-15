package com.splitixy.controller;

import com.splitixy.entity.PaymentSettlement;
import com.splitixy.entity.User;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.UserRepository;
import com.splitixy.service.BalanceService;
import com.splitixy.service.SettlementPaymentService;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
class SettlementPaymentApiController {

    private final SettlementPaymentService settlementPaymentService;

    SettlementPaymentApiController(SettlementPaymentService settlementPaymentService) {
        this.settlementPaymentService = settlementPaymentService;
    }

    @PostMapping("/group/{groupId}/settlements/{receiverId}")
    public ResponseEntity<Map<String, Object>> pay(
            @PathVariable Integer groupId,
            @PathVariable Integer receiverId,
            @RequestParam(name = "transactionReference", required = false) String transactionReference,
            HttpSession session) {
        User payer = getSessionUser(session);
        if (payer == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Sign in to make a simulated payment."));
        }
        PaymentSettlement settlement = settlementPaymentService.settle(
                groupId, payer.getId(), receiverId, null, transactionReference);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", "Payment successful!");
        body.put("transactionReference", settlement.getTransactionReference());
        body.put("amount", settlement.getAmount());
        body.put("status", settlement.getStatus());
        return ResponseEntity.ok(body);
    }

    @GetMapping("/group/{groupId}/settlements/{receiverId}/confirmation")
    public ResponseEntity<Map<String, Object>> confirmation(
            @PathVariable Integer groupId,
            @PathVariable Integer receiverId,
            HttpSession session) {
        User payer = getSessionUser(session);
        if (payer == null) {
            return ResponseEntity.status(401).body(Map.of("message", "Sign in to make a simulated payment."));
        }
        BalanceService.Debt debt = settlementPaymentService.getConfirmedDebt(
                groupId, payer.getId(), receiverId);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("creditor", debt.getCreditor());
        body.put("amount", debt.getAmount());
        body.put("groupName", debt.getGroupName());
        return ResponseEntity.ok(body);
    }

    @ExceptionHandler(SettlementPaymentService.PaymentException.class)
    public ResponseEntity<Map<String, String>> handlePaymentError(
            SettlementPaymentService.PaymentException exception) {
        return ResponseEntity.status(exception.getStatus())
                .body(Map.of("message", exception.getMessage()));
    }

    private User getSessionUser(HttpSession session) {
        Object value = session.getAttribute("loggedInUser");
        return value instanceof User user && user.getId() != null ? user : null;
    }
}

@Controller
class PaymentHistoryController {

    private final SettlementPaymentService settlementPaymentService;
    private final ExpenseGroupRepository expenseGroupRepository;
    private final UserRepository userRepository;

    PaymentHistoryController(SettlementPaymentService settlementPaymentService,
                             ExpenseGroupRepository expenseGroupRepository,
                             UserRepository userRepository) {
        this.settlementPaymentService = settlementPaymentService;
        this.expenseGroupRepository = expenseGroupRepository;
        this.userRepository = userRepository;
    }

    @GetMapping("/payment-history")
    public String paymentHistory(HttpSession session, Model model) {
        User user = getSessionUser(session);
        if (user == null) {
            return "redirect:/login";
        }
        List<PaymentSettlement> settlements = settlementPaymentService.getHistory(user);
        model.addAttribute("settlements", settlements);
        model.addAttribute("currentUserId", user.getId());
        model.addAttribute("expenseGroupRepository", expenseGroupRepository);
        model.addAttribute("userRepository", userRepository);
        Map<Integer, String> groupNames = new LinkedHashMap<>();
        Map<Integer, String> userNames = new LinkedHashMap<>();
        for (PaymentSettlement settlement : settlements) {
            expenseGroupRepository.findById(settlement.getGroupId()).ifPresent(group ->
                    groupNames.put(settlement.getGroupId(), group.getGroupName()));
            userRepository.findById(settlement.getPayerId()).ifPresent(payer ->
                    userNames.put(payer.getId(), displayName(payer)));
            userRepository.findById(settlement.getReceiverId()).ifPresent(receiver ->
                    userNames.put(receiver.getId(), displayName(receiver)));
        }
        model.addAttribute("groupNames", groupNames);
        model.addAttribute("userNames", userNames);
        return "payment-history";
    }

    private User getSessionUser(HttpSession session) {
        Object value = session.getAttribute("loggedInUser");
        return value instanceof User user && user.getId() != null ? user : null;
    }

    private String displayName(User user) {
        return user.getFullName() != null && !user.getFullName().isBlank()
                ? user.getFullName() : user.getEmail();
    }
}
