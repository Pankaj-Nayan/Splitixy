package com.splitixy.repository;

import com.splitixy.entity.Expense;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface ExpenseRepository extends JpaRepository<Expense, Integer> {

    List<Expense> findByGroupIdOrderByExpenseDateDescExpenseIdDesc(Integer groupId);
    List<Expense> findByGroupIdInOrderByExpenseDateDescExpenseIdDesc(
            List<Integer> groupIds);

    List<Expense> findByGroupIdInAndExpenseDateGreaterThanEqualAndExpenseDateLessThan(
            List<Integer> groupIds,
            LocalDateTime startInclusive,
            LocalDateTime endExclusive);

    List<Expense> findByGroupIdAndExpenseDateGreaterThanEqualAndExpenseDateLessThan(
            Integer groupId,
            LocalDateTime startInclusive,
            LocalDateTime endExclusive);

    List<Expense> findByTripIdOrderByExpenseDateDescExpenseIdDesc(Integer tripId);

    List<Expense> findByTripIdIn(java.util.Collection<Integer> tripIds);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(
            "update Expense e set e.tripId = null where e.tripId = :tripId")
    int unlinkTrip(@org.springframework.data.repository.query.Param("tripId") Integer tripId);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(
            "update Expense e set e.recurringExpenseId = null where e.recurringExpenseId = :id")
    int unlinkRecurring(@org.springframework.data.repository.query.Param("id") Integer recurringExpenseId);

}