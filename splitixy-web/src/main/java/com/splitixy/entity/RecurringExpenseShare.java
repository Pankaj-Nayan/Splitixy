package com.splitixy.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.math.BigDecimal;

/** A participant of a recurring expense; amount is set only for CUSTOM splits. */
@Embeddable
public class RecurringExpenseShare {

    @Column(name = "user_id", nullable = false)
    private Integer userId;

    @Column(name = "share_amount", precision = 19, scale = 2)
    private BigDecimal amount;

    public RecurringExpenseShare() {
    }

    public RecurringExpenseShare(Integer userId, BigDecimal amount) {
        this.userId = userId;
        this.amount = amount;
    }

    public Integer getUserId() { return userId; }
    public void setUserId(Integer userId) { this.userId = userId; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
}
