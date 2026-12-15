package com.splitixy.repository;

import com.splitixy.entity.ExpenseGroup;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ExpenseGroupRepository extends JpaRepository<ExpenseGroup, Integer> {

    List<ExpenseGroup> findByCreatedBy(Integer createdBy);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from ExpenseGroup g where g.groupId = :groupId")
    Optional<ExpenseGroup> findByIdForUpdate(@Param("groupId") Integer groupId);

}