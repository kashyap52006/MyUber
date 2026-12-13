package com.rideshare.rideservice.dto;

import java.time.LocalDateTime;

public record RideOfferResponse(
        String rideId,
        double pickupLatitude,
        double pickupLongitude,
        String pickupAddress,
        double dropLatitude,
        double dropLongitude,
        String dropAddress,
        double distanceToPickupKm,
        LocalDateTime expiresAt
) {
}
