package com.splitixy.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDateTime;

@Entity
@Table(name = "budget_alerts", uniqueConstraints = {
        @UniqueConstraint(name = "uk_budget_alert_threshold",
                columnNames = {"budget_id", "threshold_percent"})
})
public class BudgetAlert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "budget_alert_id")
    private Integer budgetAlertId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "budget_id", nullable = false)
    private GroupBudget budget;

    @Column(name = "threshold_percent", nullable = false)
    private Integer thresholdPercent;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "last_triggered_at")
    private LocalDateTime lastTriggeredAt;

    public BudgetAlert() {
    }

    public Integer getBudgetAlertId() {
        return budgetAlertId;
    }

    public void setBudgetAlertId(Integer budgetAlertId) {
        this.budgetAlertId = budgetAlertId;
    }

    public GroupBudget getBudget() {
        return budget;
    }

    public void setBudget(GroupBudget budget) {
        this.budget = budget;
    }

    public Integer getThresholdPercent() {
        return thresholdPercent;
    }

    public void setThresholdPercent(Integer thresholdPercent) {
        this.thresholdPercent = thresholdPercent;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public LocalDateTime getLastTriggeredAt() {
        return lastTriggeredAt;
    }

    public void setLastTriggeredAt(LocalDateTime lastTriggeredAt) {
        this.lastTriggeredAt = lastTriggeredAt;
    }
}
