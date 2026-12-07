package com.splitixy.repository;

import com.splitixy.entity.PaymentSettlement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PaymentSettlementRepository extends JpaRepository<PaymentSettlement, Integer> {

    List<PaymentSettlement> findByGroupIdAndStatusOrderBySettledAtDesc(Integer groupId, String status);

    List<PaymentSettlement> findByPayerIdOrReceiverIdOrderBySettledAtDesc(Integer payerId, Integer receiverId);

    Optional<PaymentSettlement> findByTransactionReference(String transactionReference);
}

