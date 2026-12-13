package com.rideshare.matchingservice.service;

import com.rideshare.matchingservice.client.LocationServiceClient;
import com.rideshare.matchingservice.dto.NearByDriverResponse;
import com.rideshare.matchingservice.event.DriverOffer;
import com.rideshare.matchingservice.event.RideDispatchEvent;
import com.rideshare.matchingservice.event.RideRequestedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class MatchingService {

    private final LocationServiceClient locationServiceClient;
    private final KafkaTemplate<String, RideDispatchEvent> kafkaTemplate;

    private static final String RIDE_DISPATCH_TOPIC = "ride.dispatch";
    private static final double DEFAULT_SEARCH_RADIUS_KM = 5.0;

    public void matchDriversForRide(RideRequestedEvent event) {
        List<DriverOffer> offers = locationServiceClient.getNearByDrivers(
                event.getPickupLatitude(),
                event.getPickupLongitude(),
                DEFAULT_SEARCH_RADIUS_KM
        ).stream()
                .map(driver -> new DriverOffer(
                        driver.getDriverId(),
                        driver.getLatitude(),
                        driver.getLongitude(),
                        driver.getDistanceInKm()
                ))
                .toList();

        kafkaTemplate.send(
                RIDE_DISPATCH_TOPIC,
                event.getRideId(),
                new RideDispatchEvent(event.getRideId(), offers)
        );
        log.info("Published {} driver offers for ride {}", offers.size(), event.getRideId());
    }
}