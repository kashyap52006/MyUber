package com.rideshare.rideservice.event;

public record DriverOffer(
        String driverId,
        double driverLatitude,
        double driverLongitude,
        double distanceToPickupKm
) {
}
