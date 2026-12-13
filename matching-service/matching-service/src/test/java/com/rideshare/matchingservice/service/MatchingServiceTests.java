package com.rideshare.matchingservice.service;

import com.rideshare.matchingservice.client.LocationServiceClient;
import com.rideshare.matchingservice.dto.NearByDriverResponse;
import com.rideshare.matchingservice.event.RideDispatchEvent;
import com.rideshare.matchingservice.event.RideRequestedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MatchingServiceTests {

    @Mock
    private LocationServiceClient locationServiceClient;

    @Mock
    private KafkaTemplate<String, RideDispatchEvent> kafkaTemplate;

    @InjectMocks
    private MatchingService matchingService;

    @Test
    void dispatchesOffersToEveryNearbyDriverInOneEvent() {
        when(locationServiceClient.getNearByDrivers(37.5, -122.2, 5.0))
                .thenReturn(List.of(
                        new NearByDriverResponse("driver-1", 37.51, -122.21, 1.1),
                        new NearByDriverResponse("driver-2", 37.52, -122.22, 2.2)
                ));

        matchingService.matchDriversForRide(requestedRide());

        ArgumentCaptor<RideDispatchEvent> eventCaptor = ArgumentCaptor.forClass(RideDispatchEvent.class);
        verify(kafkaTemplate).send(eq("ride.dispatch"), eq("ride-1"), eventCaptor.capture());
        assertThat(eventCaptor.getValue().rideId()).isEqualTo("ride-1");
        assertThat(eventCaptor.getValue().offers())
                .extracting("driverId")
                .containsExactly("driver-1", "driver-2");
    }

    @Test
    void publishesEmptyDispatchWhenNoDriverIsNearby() {
        when(locationServiceClient.getNearByDrivers(37.5, -122.2, 5.0))
                .thenReturn(List.of());

        matchingService.matchDriversForRide(requestedRide());

        ArgumentCaptor<RideDispatchEvent> eventCaptor = ArgumentCaptor.forClass(RideDispatchEvent.class);
        verify(kafkaTemplate).send(eq("ride.dispatch"), eq("ride-1"), eventCaptor.capture());
        assertThat(eventCaptor.getValue().offers()).isEmpty();
    }

    private RideRequestedEvent requestedRide() {
        return new RideRequestedEvent(
                "ride-1",
                "rider-1",
                37.5,
                -122.2,
                "Pickup",
                37.6,
                -122.3,
                "Dropoff"
        );
    }
}
