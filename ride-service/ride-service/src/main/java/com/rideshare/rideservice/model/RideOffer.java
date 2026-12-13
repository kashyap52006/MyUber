package com.rideshare.rideservice.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDateTime;

@Entity
@Table(
        name = "ride_offers",
        uniqueConstraints = @UniqueConstraint(columnNames = {"ride_id", "driver_id"})
)
public class RideOffer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "ride_id", nullable = false)
    private String rideId;

    @Column(name = "driver_id", nullable = false)
    private String driverId;

    @Column(nullable = false)
    private double distanceToPickupKm;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RideOfferStatus status;

    @Column(nullable = false)
    private LocalDateTime offeredAt;

    protected RideOffer() {
    }

    public RideOffer(String rideId, String driverId, double distanceToPickupKm, LocalDateTime offeredAt) {
        this.rideId = rideId;
        this.driverId = driverId;
        this.distanceToPickupKm = distanceToPickupKm;
        this.status = RideOfferStatus.PENDING;
        this.offeredAt = offeredAt;
    }

    public Long getId() {
        return id;
    }

    public String getRideId() {
        return rideId;
    }

    public String getDriverId() {
        return driverId;
    }

    public double getDistanceToPickupKm() {
        return distanceToPickupKm;
    }

    public RideOfferStatus getStatus() {
        return status;
    }

    public LocalDateTime getOfferedAt() {
        return offeredAt;
    }

    public void setStatus(RideOfferStatus status) {
        this.status = status;
    }
}
