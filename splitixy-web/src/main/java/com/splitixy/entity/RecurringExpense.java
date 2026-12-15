package com.splitixy.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * A schedule that creates ordinary group expenses (through ExpenseService) on a repeating rule.
 * Occurrence dates are always computed from {@link #anchorDate} and an index, so month-end
 * dates never drift (31 Jan, 28 Feb, 31 Mar, ...).
 */
@Entity
@Table(name = "recurring_expenses", indexes = {
        @Index(name = "idx_recurring_status_next", columnList = "status,next_occurrence_date"),
        @Index(name = "idx_recurring_group", columnList = "group_id")})
public class RecurringExpense {

    public enum Frequency { DAILY, WEEKLY, MONTHLY, YEARLY }

    public enum Status { ACTIVE, PAUSED, CANCELLED, ENDED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "recurring_expense_id")
    private Integer recurringExpenseId;

    @Version
    private Long version;

    @Column(name = "group_id", nullable = false)
    private Integer groupId;

    @Column(nullable = false, length = 255)
    private String description;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(length = 3, nullable = false)
    private String currency = "INR";

    @Column(length = 64)
    private String category;

    @Column(name = "paid_by", nullable = false)
    private Integer paidBy;

    @Column(name = "split_type", nullable = false, length = 10)
    private String splitType;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "recurring_expense_shares",
            joinColumns = @JoinColumn(name = "recurring_expense_id"))
    @OrderBy("userId")
    private List<RecurringExpenseShare> shares = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Frequency frequency;

    @Column(name = "interval_count", nullable = false)
    private int intervalCount = 1;

    /** First date of the schedule as entered. */
    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    /** Date occurrence 0 is computed from; reset when the rule is edited. */
    @Column(name = "anchor_date", nullable = false)
    private LocalDate anchorDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "next_index", nullable = false)
    private int nextIndex;

    @Column(name = "next_occurrence_date")
    private LocalDate nextOccurrenceDate;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Status status = Status.ACTIVE;

    @Column(name = "status_reason", length = 255)
    private String statusReason;

    /** True when the system paused the schedule (e.g. a member left), so users get a notification. */
    @Column(name = "paused_by_system", nullable = false)
    private boolean pausedBySystem;

    @Column(name = "last_generated_date")
    private LocalDate lastGeneratedDate;

    @Column(name = "created_by", nullable = false)
    private Integer createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Integer getRecurringExpenseId() { return recurringExpenseId; }
    public void setRecurringExpenseId(Integer id) { this.recurringExpenseId = id; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
    public Integer getGroupId() { return groupId; }
    public void setGroupId(Integer groupId) { this.groupId = groupId; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public Integer getPaidBy() { return paidBy; }
    public void setPaidBy(Integer paidBy) { this.paidBy = paidBy; }
    public String getSplitType() { return splitType; }
    public void setSplitType(String splitType) { this.splitType = splitType; }
    public List<RecurringExpenseShare> getShares() { return shares; }
    public void setShares(List<RecurringExpenseShare> shares) { this.shares = shares; }
    public Frequency getFrequency() { return frequency; }
    public void setFrequency(Frequency frequency) { this.frequency = frequency; }
    public int getIntervalCount() { return intervalCount; }
    public void setIntervalCount(int intervalCount) { this.intervalCount = intervalCount; }
    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
    public LocalDate getAnchorDate() { return anchorDate; }
    public void setAnchorDate(LocalDate anchorDate) { this.anchorDate = anchorDate; }
    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
    public int getNextIndex() { return nextIndex; }
    public void setNextIndex(int nextIndex) { this.nextIndex = nextIndex; }
    public LocalDate getNextOccurrenceDate() { return nextOccurrenceDate; }
    public void setNextOccurrenceDate(LocalDate nextOccurrenceDate) { this.nextOccurrenceDate = nextOccurrenceDate; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public String getStatusReason() { return statusReason; }
    public void setStatusReason(String statusReason) { this.statusReason = statusReason; }
    public boolean isPausedBySystem() { return pausedBySystem; }
    public void setPausedBySystem(boolean pausedBySystem) { this.pausedBySystem = pausedBySystem; }
    public LocalDate getLastGeneratedDate() { return lastGeneratedDate; }
    public void setLastGeneratedDate(LocalDate lastGeneratedDate) { this.lastGeneratedDate = lastGeneratedDate; }
    public Integer getCreatedBy() { return createdBy; }
    public void setCreatedBy(Integer createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
