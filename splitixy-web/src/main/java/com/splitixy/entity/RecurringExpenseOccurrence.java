package com.splitixy.entity;

import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** One generated occurrence. The unique key makes a second run for the same date fail instead of duplicating. */
@Entity
@Table(name = "recurring_expense_occurrences", uniqueConstraints = @UniqueConstraint(
        name = "uk_recurring_occurrence", columnNames = {"recurring_expense_id", "occurrence_date"}))
public class RecurringExpenseOccurrence {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "occurrence_id")
    private Integer occurrenceId;

    @Column(name = "recurring_expense_id", nullable = false)
    private Integer recurringExpenseId;

    @Column(name = "occurrence_date", nullable = false)
    private LocalDate occurrenceDate;

    /** Null once the generated expense has been deleted by a user. */
    @Column(name = "expense_id")
    private Integer expenseId;

    @Column(name = "generated_at", nullable = false)
    private LocalDateTime generatedAt;

    public RecurringExpenseOccurrence() {
    }

    public RecurringExpenseOccurrence(Integer recurringExpenseId, LocalDate occurrenceDate, Integer expenseId) {
        this.recurringExpenseId = recurringExpenseId;
        this.occurrenceDate = occurrenceDate;
        this.expenseId = expenseId;
        this.generatedAt = LocalDateTime.now();
    }

    public Integer getOccurrenceId() { return occurrenceId; }
    public void setOccurrenceId(Integer occurrenceId) { this.occurrenceId = occurrenceId; }
    public Integer getRecurringExpenseId() { return recurringExpenseId; }
    public void setRecurringExpenseId(Integer id) { this.recurringExpenseId = id; }
    public LocalDate getOccurrenceDate() { return occurrenceDate; }
    public void setOccurrenceDate(LocalDate occurrenceDate) { this.occurrenceDate = occurrenceDate; }
    public Integer getExpenseId() { return expenseId; }
    public void setExpenseId(Integer expenseId) { this.expenseId = expenseId; }
    public LocalDateTime getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(LocalDateTime generatedAt) { this.generatedAt = generatedAt; }
}
