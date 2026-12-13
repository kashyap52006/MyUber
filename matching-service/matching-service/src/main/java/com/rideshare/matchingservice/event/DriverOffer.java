package com.rideshare.matchingservice.event;

public record DriverOffer(
        String driverId,
        double driverLatitude,
        double driverLongitude,
        double distanceToPickupKm
) {
}
