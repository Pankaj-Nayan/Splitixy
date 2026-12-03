package com.splitixy.service;

import com.splitixy.entity.BudgetAlert;
import com.splitixy.entity.GroupBudget;

import java.math.BigDecimal;
import java.util.List;

public record GroupBudgetSummary(
        GroupBudget budget,
        BigDecimal spent,
        BigDecimal remaining,
        BigDecimal percentConsumed,
        BigDecimal averageDailySpending,
        String status,
        boolean canManage,
        boolean hasExpenses,
        List<CategoryProgress> categories,
        List<SpendingPoint> categorySpending,
        List<SpendingPoint> spendingTrend,
        List<BudgetAlert> activeAlerts) {

    public record CategoryProgress(
            String name,
            BigDecimal allocated,
            BigDecimal spent,
            BigDecimal percentConsumed) {
    }

    public record SpendingPoint(String label, BigDecimal amount) {
    }
}
