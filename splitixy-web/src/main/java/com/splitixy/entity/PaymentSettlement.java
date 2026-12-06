package com.splitixy.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "payment_settlements",
        uniqueConstraints = @UniqueConstraint(name = "uk_payment_settlement_reference",
                columnNames = "transaction_reference"))
public class PaymentSettlement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "settlement_id")
    private Integer settlementId;

    @Column(name = "payer_id", nullable = false)
    private Integer payerId;

    @Column(name = "receiver_id", nullable = false)
    private Integer receiverId;

    @Column(name = "group_id", nullable = false)
    private Integer groupId;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "transaction_reference", nullable = false, length = 64)
    private String transactionReference;

    @Column(nullable = false, length = 16)
    private String status = "SUCCESS";

    @Column(name = "simulated", nullable = false)
    private boolean simulated = true;

    @Column(name = "settled_at", nullable = false)
    private LocalDateTime settledAt;

    @PrePersist
    void setDefaults() {
        if (settledAt == null) {
            settledAt = LocalDateTime.now();
        }
        if (status == null) {
            status = "SUCCESS";
        }
    }

    public Integer getSettlementId() { return settlementId; }
    public void setSettlementId(Integer settlementId) { this.settlementId = settlementId; }
    public Integer getPayerId() { return payerId; }
    public void setPayerId(Integer payerId) { this.payerId = payerId; }
    public Integer getReceiverId() { return receiverId; }
    public void setReceiverId(Integer receiverId) { this.receiverId = receiverId; }
    public Integer getGroupId() { return groupId; }
    public void setGroupId(Integer groupId) { this.groupId = groupId; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public String getTransactionReference() { return transactionReference; }
    public void setTransactionReference(String transactionReference) { this.transactionReference = transactionReference; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public boolean isSimulated() { return simulated; }
    public void setSimulated(boolean simulated) { this.simulated = simulated; }
    public LocalDateTime getSettledAt() { return settledAt; }
    public void setSettledAt(LocalDateTime settledAt) { this.settledAt = settledAt; }
}

