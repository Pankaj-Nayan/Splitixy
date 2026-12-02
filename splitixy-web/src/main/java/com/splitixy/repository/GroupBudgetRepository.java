package com.splitixy.repository;

import com.splitixy.entity.GroupBudget;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface GroupBudgetRepository extends JpaRepository<GroupBudget, Integer> {

    List<GroupBudget> findByGroup_GroupIdOrderByStartDateDescBudgetIdDesc(Integer groupId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from GroupBudget b where b.budgetId = :budgetId "
            + "and b.group.groupId = :groupId")
    Optional<GroupBudget> findForUpdate(
            @Param("budgetId") Integer budgetId,
            @Param("groupId") Integer groupId);

    @Query("""
            select count(b) > 0 from GroupBudget b
            where b.group.groupId = :groupId
              and b.startDate <= :endDate
              and b.endDate >= :startDate
              and (:excludedBudgetId is null or b.budgetId <> :excludedBudgetId)
            """)
    boolean existsOverlappingBudget(
            @Param("groupId") Integer groupId,
            @Param("startDate") LocalDate startDate,
            @Param("endDate") LocalDate endDate,
            @Param("excludedBudgetId") Integer excludedBudgetId);
}
