package com.splitixy.service;

import com.splitixy.entity.ExpenseGroup;
import com.splitixy.entity.PaymentSettlement;
import com.splitixy.entity.User;
import com.splitixy.repository.ExpenseGroupRepository;
import com.splitixy.repository.PaymentSettlementRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SettlementPaymentServiceTest {

    @Mock private ExpenseGroupRepository expenseGroupRepository;
    @Mock private PaymentSettlementRepository settlementRepository;
    @Mock private BalanceService balanceService;
    @Mock private GroupMemberService groupMemberService;

    private SettlementPaymentService service;

    @BeforeEach
    void setUp() {
        service = new SettlementPaymentService(expenseGroupRepository,
                settlementRepository, balanceService, groupMemberService);
        ExpenseGroup group = new ExpenseGroup();
        group.setGroupId(10);
        group.setGroupName("Trip");
        lenient().when(expenseGroupRepository.findByIdForUpdate(10)).thenReturn(Optional.of(group));
        lenient().when(groupMemberService.isMember(10, 1)).thenReturn(true);
        lenient().when(groupMemberService.isMember(10, 2)).thenReturn(true);
        lenient().when(balanceService.calculateDebts(10)).thenReturn(List.of(
                new BalanceService.Debt(10, 1, 2, "John", "Pankaj", "Trip",
                        new BigDecimal("500.00"))));
        lenient().when(settlementRepository.save(any(PaymentSettlement.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void fullSettlementRecordsTheActualDebtAndReference() {
        PaymentSettlement settlement = service.settle(10, 1, 2, null, "SIM-FULL");
        assertEquals(new BigDecimal("500.00"), settlement.getAmount());
        assertEquals(1, settlement.getPayerId());
        assertEquals(2, settlement.getReceiverId());
        assertEquals("SUCCESS", settlement.getStatus());
        assertTrue(settlement.isSimulated());
        assertEquals("SIM-FULL", settlement.getTransactionReference());
    }

    @Test
    void partialSettlementAllowsOnlyTheRemainingAmount() {
        PaymentSettlement settlement = service.settle(10, 1, 2,
                new BigDecimal("200.00"), "SIM-PARTIAL");
        assertEquals(new BigDecimal("200.00"), settlement.getAmount());
    }

    @Test
    void rejectsZeroNegativeAndExcessiveAmounts() {
        assertThrows(SettlementPaymentService.PaymentException.class,
                () -> service.settle(10, 1, 2, BigDecimal.ZERO, "ZERO"));
        assertThrows(SettlementPaymentService.PaymentException.class,
                () -> service.settle(10, 1, 2, new BigDecimal("-1.00"), "NEGATIVE"));
        assertThrows(SettlementPaymentService.PaymentException.class,
                () -> service.settle(10, 1, 2, new BigDecimal("500.01"), "EXCESS"));
    }

    @Test
    void rejectsUnauthorizedOrAlreadySettledDebt() {
        assertThrows(SettlementPaymentService.PaymentException.class,
                () -> service.settle(10, 2, 1, null, "SELF-ORDER"));

        when(balanceService.calculateDebts(10)).thenReturn(List.of());
        assertThrows(SettlementPaymentService.PaymentException.class,
                () -> service.settle(10, 1, 2, null, "SETTLED"));
    }

    @Test
    void duplicateReferenceReturnsTheExistingSettlement() {
        PaymentSettlement existing = new PaymentSettlement();
        existing.setGroupId(10);
        existing.setPayerId(1);
        existing.setReceiverId(2);
        existing.setAmount(new BigDecimal("500.00"));
        existing.setStatus("SUCCESS");
        existing.setTransactionReference("DUPLICATE");
        when(settlementRepository.findByTransactionReference("DUPLICATE"))
                .thenReturn(Optional.of(existing));

        PaymentSettlement result = service.settle(10, 1, 2, null, "DUPLICATE");
        assertSame(existing, result);
        verify(settlementRepository, never()).save(any());
    }

    @Test
    void paymentHistoryOnlyUsesTheLoggedInUsersRelationships() {
        User user = new User();
        user.setId(1);
        PaymentSettlement settlement = new PaymentSettlement();
        when(settlementRepository.findByPayerIdOrReceiverIdOrderBySettledAtDesc(1, 1))
                .thenReturn(List.of(settlement));
        assertEquals(List.of(settlement), service.getHistory(user));
    }
}
