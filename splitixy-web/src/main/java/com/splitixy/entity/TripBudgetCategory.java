package com.splitixy.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;

@Entity
@Table(name = "trip_budget_categories", uniqueConstraints = @UniqueConstraint(
        name = "uk_trip_budget_category", columnNames = {"trip_id", "category_name"}))
public class TripBudgetCategory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "trip_budget_category_id")
    private Integer tripBudgetCategoryId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "trip_id", nullable = false)
    private Trip trip;

    @Column(name = "category_name", nullable = false, length = 64)
    private String categoryName;

    @Column(name = "allocated_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal allocatedAmount;

    public TripBudgetCategory() {
    }

    public TripBudgetCategory(Trip trip, String categoryName, BigDecimal allocatedAmount) {
        this.trip = trip;
        this.categoryName = categoryName;
        this.allocatedAmount = allocatedAmount;
    }

    public Integer getTripBudgetCategoryId() { return tripBudgetCategoryId; }
    public void setTripBudgetCategoryId(Integer id) { this.tripBudgetCategoryId = id; }
    public Trip getTrip() { return trip; }
    public void setTrip(Trip trip) { this.trip = trip; }
    public String getCategoryName() { return categoryName; }
    public void setCategoryName(String categoryName) { this.categoryName = categoryName; }
    public BigDecimal getAllocatedAmount() { return allocatedAmount; }
    public void setAllocatedAmount(BigDecimal allocatedAmount) { this.allocatedAmount = allocatedAmount; }
}
