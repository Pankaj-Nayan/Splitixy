package com.splitixy.service;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.PaymentSettlement;
import com.splitixy.entity.User;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.PaymentSettlementRepository;
import jakarta.transaction.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

@Service
public class SettlementPaymentService {

    private final ExpenseGroupRepository expenseGroupRepository;
    private final PaymentSettlementRepository paymentSettlementRepository;
    private final BalanceService balanceService;
    private final GroupMemberService groupMemberService;

    public SettlementPaymentService(
            ExpenseGroupRepository expenseGroupRepository,
            PaymentSettlementRepository paymentSettlementRepository,
            BalanceService balanceService,
            GroupMemberService groupMemberService) {
        this.expenseGroupRepository = expenseGroupRepository;
        this.paymentSettlementRepository = paymentSettlementRepository;
        this.balanceService = balanceService;
        this.groupMemberService = groupMemberService;
    }

    @Transactional
    public PaymentSettlement settle(
            Integer groupId,
            Integer payerId,
            Integer receiverId,
            BigDecimal requestedAmount,
            String requestedReference) {
        if (payerId == null || payerId.equals(receiverId)) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "A payment cannot be made to yourself.");
        }
        ExpenseGroup group = expenseGroupRepository.findByIdForUpdate(groupId)
                .orElseThrow(() -> new PaymentException(HttpStatus.NOT_FOUND, "This group could not be found."));
        if (!groupMemberService.isMember(groupId, payerId)
                || !groupMemberService.isMember(groupId, receiverId)) {
            throw new PaymentException(HttpStatus.FORBIDDEN,
                    "Both members must belong to this group.");
        }

        String reference = requestedReference == null || requestedReference.isBlank()
                ? "SIM-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16).toUpperCase()
                : requestedReference.trim();
        if (reference.length() > 64) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "The transaction reference is invalid.");
        }

        var existing = paymentSettlementRepository.findByTransactionReference(reference);
        if (existing.isPresent()) {
            PaymentSettlement settlement = existing.get();
            if (!groupId.equals(settlement.getGroupId())
                    || !payerId.equals(settlement.getPayerId())
                    || !receiverId.equals(settlement.getReceiverId())) {
                throw new PaymentException(HttpStatus.CONFLICT,
                        "This transaction reference was already used for a different payment.");
            }
            return settlement;
        }

        List<BalanceService.Debt> debts;
        try {
            debts = balanceService.calculateDebts(groupId);
        } catch (BalanceService.IncompleteExpenseDataException exception) {
            throw new PaymentException(HttpStatus.CONFLICT,
                    "The group balances need review before a payment can be processed.");
        }

        BalanceService.Debt debt = debts.stream()
                .filter(item -> payerId.equals(item.getDebtorId())
                        && receiverId.equals(item.getCreditorId()))
                .findFirst()
                .orElseThrow(() -> new PaymentException(HttpStatus.CONFLICT,
                        "This outstanding debt no longer exists or is already settled."));

        BigDecimal outstanding = debt.getAmount().setScale(2, RoundingMode.HALF_UP);
        BigDecimal amount;
        if (requestedAmount == null) {
            amount = outstanding;
        } else {
            amount = requestedAmount.setScale(2, RoundingMode.HALF_UP);
            if (amount.signum() <= 0) {
                throw new PaymentException(HttpStatus.BAD_REQUEST,
                        "The settlement amount must be positive.");
            }
            if (amount.compareTo(outstanding) > 0) {
                throw new PaymentException(HttpStatus.BAD_REQUEST,
                        "The settlement amount cannot exceed the outstanding debt.");
            }
        }

        PaymentSettlement settlement = new PaymentSettlement();
        settlement.setPayerId(payerId);
        settlement.setReceiverId(receiverId);
        settlement.setGroupId(groupId);
        settlement.setAmount(amount);
        settlement.setStatus("SUCCESS");
        settlement.setSimulated(true);
        settlement.setTransactionReference(reference);
        return paymentSettlementRepository.save(settlement);
    }

    public List<PaymentSettlement> getHistory(User user) {
        if (user == null || user.getId() == null) {
            throw new PaymentException(HttpStatus.UNAUTHORIZED, "Sign in to view payment history.");
        }
        return paymentSettlementRepository.findByPayerIdOrReceiverIdOrderBySettledAtDesc(
                user.getId(), user.getId());
    }

    public BalanceService.Debt getConfirmedDebt(Integer groupId, Integer payerId, Integer receiverId) {
        if (payerId == null || payerId.equals(receiverId)) {
            throw new PaymentException(HttpStatus.BAD_REQUEST, "A payment cannot be made to yourself.");
        }
        if (!expenseGroupRepository.existsById(groupId)
                || !groupMemberService.isMember(groupId, payerId)
                || !groupMemberService.isMember(groupId, receiverId)) {
            throw new PaymentException(HttpStatus.FORBIDDEN,
                    "This payment is not valid for both members of the group.");
        }
        try {
            return balanceService.calculateDebts(groupId).stream()
                    .filter(debt -> payerId.equals(debt.getDebtorId())
                            && receiverId.equals(debt.getCreditorId()))
                    .findFirst()
                    .orElseThrow(() -> new PaymentException(HttpStatus.CONFLICT,
                            "This outstanding debt no longer exists or is already settled."));
        } catch (BalanceService.IncompleteExpenseDataException exception) {
            throw new PaymentException(HttpStatus.CONFLICT,
                    "The group balances need review before a payment can be processed.");
        }
    }

    public static class PaymentException extends RuntimeException {
        private final HttpStatus status;

        public PaymentException(HttpStatus status, String message) {
            super(message);
            this.status = status;
        }

        public HttpStatus getStatus() {
            return status;
        }
    }
}
