package com.rideshare.matchingservice.event;

import java.util.List;

public record RideDispatchEvent(String rideId, List<DriverOffer> offers) {
}
