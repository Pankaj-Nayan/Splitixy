package com.splitixy.repository;

import com.splitixy.entity.BudgetAlert;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface BudgetAlertRepository extends JpaRepository<BudgetAlert, Integer> {

    List<BudgetAlert> findByBudget_BudgetIdAndActiveTrueOrderByThresholdPercent(
            Integer budgetId);

    Optional<BudgetAlert> findByBudget_BudgetIdAndThresholdPercent(
            Integer budgetId,
            Integer thresholdPercent);

    void deleteByBudget_BudgetId(Integer budgetId);
}
