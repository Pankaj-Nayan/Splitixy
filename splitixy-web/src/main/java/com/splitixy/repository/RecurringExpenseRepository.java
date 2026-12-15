package com.splitixy.repository;

import com.splitixy.entity.RecurringExpense;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface RecurringExpenseRepository extends JpaRepository<RecurringExpense, Integer> {

    @Query("select r.recurringExpenseId from RecurringExpense r where r.status = :status "
            + "and r.nextOccurrenceDate <= :today order by r.nextOccurrenceDate, r.recurringExpenseId")
    List<Integer> findDueIds(@Param("status") RecurringExpense.Status status, @Param("today") LocalDate today);

    List<RecurringExpense> findByGroupIdInOrderByNextOccurrenceDateAscRecurringExpenseIdAsc(
            Collection<Integer> groupIds);
}
