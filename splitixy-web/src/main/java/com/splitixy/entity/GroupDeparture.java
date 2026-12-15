package com.splitixy.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/**
 * Records that a member left a group. Their past expenses stay in the group; this record lets
 * balance calculations accept them as a former member instead of treating the data as broken.
 */
@Entity
@Table(name = "group_departures", uniqueConstraints = @UniqueConstraint(
        name = "uk_group_departure", columnNames = {"group_id", "user_id"}))
public class GroupDeparture {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "departure_id")
    private Integer departureId;

    @Column(name = "group_id", nullable = false)
    private Integer groupId;

    @Column(name = "user_id", nullable = false)
    private Integer userId;

    @Column(name = "left_at", nullable = false)
    private LocalDateTime leftAt;

    public GroupDeparture() {
    }

    public GroupDeparture(Integer groupId, Integer userId, LocalDateTime leftAt) {
        this.groupId = groupId;
        this.userId = userId;
        this.leftAt = leftAt;
    }

    public Integer getDepartureId() { return departureId; }
    public void setDepartureId(Integer departureId) { this.departureId = departureId; }
    public Integer getGroupId() { return groupId; }
    public void setGroupId(Integer groupId) { this.groupId = groupId; }
    public Integer getUserId() { return userId; }
    public void setUserId(Integer userId) { this.userId = userId; }
    public LocalDateTime getLeftAt() { return leftAt; }
    public void setLeftAt(LocalDateTime leftAt) { this.leftAt = leftAt; }
}
