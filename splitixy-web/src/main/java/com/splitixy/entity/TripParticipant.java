package com.splitixy.entity;

import jakarta.persistence.*;

@Entity
@Table(name = "trip_participants", uniqueConstraints = @UniqueConstraint(
        name = "uk_trip_participant", columnNames = {"trip_id", "user_id"}))
public class TripParticipant {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "trip_participant_id")
    private Integer tripParticipantId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "trip_id", nullable = false)
    private Trip trip;

    @Column(name = "user_id", nullable = false)
    private Integer userId;

    public TripParticipant() {
    }

    public TripParticipant(Trip trip, Integer userId) {
        this.trip = trip;
        this.userId = userId;
    }

    public Integer getTripParticipantId() { return tripParticipantId; }
    public void setTripParticipantId(Integer tripParticipantId) { this.tripParticipantId = tripParticipantId; }
    public Trip getTrip() { return trip; }
    public void setTrip(Trip trip) { this.trip = trip; }
    public Integer getUserId() { return userId; }
    public void setUserId(Integer userId) { this.userId = userId; }
}
