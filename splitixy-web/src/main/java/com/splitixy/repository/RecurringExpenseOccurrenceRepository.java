package com.splitixy.repository;

import com.splitixy.entity.RecurringExpenseOccurrence;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface RecurringExpenseOccurrenceRepository extends JpaRepository<RecurringExpenseOccurrence, Integer> {

    boolean existsByRecurringExpenseIdAndOccurrenceDate(Integer recurringExpenseId, LocalDate occurrenceDate);

    List<RecurringExpenseOccurrence> findByRecurringExpenseIdOrderByOccurrenceDateDesc(Integer recurringExpenseId);

    @Modifying
    @Query("delete from RecurringExpenseOccurrence o where o.recurringExpenseId = :id")
    int deleteBySchedule(@Param("id") Integer recurringExpenseId);

    @Modifying
    @Query("update RecurringExpenseOccurrence o set o.expenseId = null where o.expenseId = :expenseId")
    int unlinkExpense(@Param("expenseId") Integer expenseId);
}
