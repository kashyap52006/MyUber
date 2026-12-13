package com.rideshare.rideservice.service;

import com.rideshare.rideservice.dto.RideResponse;
import com.rideshare.rideservice.event.DriverOffer;
import com.rideshare.rideservice.event.RideDispatchEvent;
import com.rideshare.rideservice.event.RideRequestedEvent;
import com.rideshare.rideservice.model.Ride;
import com.rideshare.rideservice.model.RideOffer;
import com.rideshare.rideservice.model.RideOfferStatus;
import com.rideshare.rideservice.model.RideStatus;
import com.rideshare.rideservice.repository.RideOfferRepository;
import com.rideshare.rideservice.repository.RideRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RideServiceDispatchTests {

    @Mock
    private RideRepository rideRepository;

    @Mock
    private RideOfferRepository rideOfferRepository;

    @Mock
    private KafkaTemplate<String, RideRequestedEvent> kafkaTemplate;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private RideEventStreamService rideEventStreamService;

    @InjectMocks
    private RideService rideService;

    private Ride ride;
    private RideOffer offer;

    @BeforeEach
    void setUp() {
        ride = new Ride();
        ride.setId("ride-1");
        ride.setRiderId("rider-1");
        ride.setPickupLatitude(37.5);
        ride.setPickupLongitude(-122.2);
        ride.setPickupAddress("Pickup");
        ride.setDropLatitude(37.6);
        ride.setDropLongitude(-122.3);
        ride.setDropAddress("Dropoff");
        ride.setStatus(RideStatus.MATCHING);
        ride.setMatchingExpiresAt(LocalDateTime.now().plusSeconds(30));
        ride.setOtpFailedAttempts(0);

        offer = new RideOffer("ride-1", "driver-1", 1.2, LocalDateTime.now());
    }

    @Test
    void acceptingOfferClaimsRideAndOnlyNotifiesRiderWithOtp() {
        when(rideRepository.findById("ride-1"))
                .thenReturn(Optional.of(ride), Optional.of(acceptedRide()));
        when(rideOfferRepository.findByRideIdAndDriverId("ride-1", "driver-1"))
                .thenReturn(Optional.of(offer));
        when(passwordEncoder.encode(anyString())).thenReturn("hashed-code");
        when(rideRepository.claimRide(
                eq("ride-1"),
                eq("driver-1"),
                eq("hashed-code"),
                any(LocalDateTime.class),
                any(LocalDateTime.class),
                eq(RideStatus.MATCHING),
                eq(RideStatus.ACCEPTED)
        )).thenReturn(1);
        when(rideOfferRepository.findByRideId("ride-1")).thenReturn(List.of(offer));

        RideResponse response = rideService.acceptOffer("ride-1", "driver-1");

        assertThat(response.getStatus()).isEqualTo(RideStatus.ACCEPTED);
        assertThat(response.getDriverId()).isEqualTo("driver-1");
        verify(rideEventStreamService).sendRideUpdate(
                eq("rider-1"),
                org.mockito.ArgumentMatchers.argThat(notification ->
                        notification.startOtp() != null
                                && notification.startOtp().matches("\\d{6}")
                )
        );
        verify(rideRepository).claimRide(
                eq("ride-1"),
                eq("driver-1"),
                eq("hashed-code"),
                any(LocalDateTime.class),
                any(LocalDateTime.class),
                eq(RideStatus.MATCHING),
                eq(RideStatus.ACCEPTED)
        );
    }

    @Test
    void driverWithoutPendingOfferCannotAccept() {
        when(rideRepository.findById("ride-1")).thenReturn(Optional.of(ride));
        when(rideOfferRepository.findByRideIdAndDriverId("ride-1", "driver-2"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> rideService.acceptOffer("ride-1", "driver-2"))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN)
                );
    }

    @Test
    void dispatchPersistsAndNotifiesEveryNearbyDriver() {
        ride.setMatchingExpiresAt(null);
        when(rideRepository.findById("ride-1")).thenReturn(Optional.of(ride));
        when(rideOfferRepository.findByRideIdAndDriverId(anyString(), anyString()))
                .thenReturn(Optional.empty());

        rideService.processDispatch(new RideDispatchEvent("ride-1", List.of(
                new DriverOffer("driver-1", 37.51, -122.21, 1.1),
                new DriverOffer("driver-2", 37.52, -122.22, 2.2)
        )));

        verify(rideOfferRepository).saveAll(org.mockito.ArgumentMatchers.argThat(offers ->
                StreamSupport.stream(offers.spliterator(), false).count() == 2
        ));
        verify(rideEventStreamService).sendOffer(eq("driver-1"), any());
        verify(rideEventStreamService).sendOffer(eq("driver-2"), any());
        assertThat(ride.getMatchingExpiresAt())
                .isAfter(LocalDateTime.now().plusSeconds(28))
                .isBefore(LocalDateTime.now().plusSeconds(31));
    }

    @Test
    void wrongOtpIncrementsFailedAttempts() {
        Ride accepted = acceptedRide();
        accepted.setOtpFailedAttempts(0);
        when(rideRepository.findById("ride-1")).thenReturn(Optional.of(accepted));
        when(passwordEncoder.matches("123456", "hashed-code")).thenReturn(false);
        when(rideRepository.incrementOtpFailedAttempts(
                "ride-1",
                RideStatus.ACCEPTED,
                5
        )).thenReturn(1);

        assertThatThrownBy(() -> rideService.startRide("ride-1", "driver-1", "123456"))
                .isInstanceOf(InvalidStartCodeException.class)
                .hasMessageContaining("4 attempts remaining");

        verify(rideRepository).incrementOtpFailedAttempts("ride-1", RideStatus.ACCEPTED, 5);
    }

    @Test
    void correctOtpStartsRideAndNotifiesRider() {
        Ride accepted = acceptedRide();
        when(rideRepository.findById("ride-1")).thenReturn(Optional.of(accepted));
        when(passwordEncoder.matches("123456", "hashed-code")).thenReturn(true);
        when(rideRepository.save(accepted)).thenReturn(accepted);

        RideResponse response = rideService.startRide("ride-1", "driver-1", "123456");

        assertThat(response.getStatus()).isEqualTo(RideStatus.RIDE_STARTED);
        assertThat(accepted.getStartedAt()).isNotNull();
        verify(rideEventStreamService).sendRideUpdate(eq("rider-1"), any());
    }

    @Test
    void unassignedDriverCannotStartRide() {
        Ride accepted = acceptedRide();
        when(rideRepository.findById("ride-1")).thenReturn(Optional.of(accepted));

        assertThatThrownBy(() -> rideService.startRide("ride-1", "driver-2", "123456"))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN)
                );
    }

    private Ride acceptedRide() {
        Ride accepted = new Ride();
        accepted.setId("ride-1");
        accepted.setRiderId("rider-1");
        accepted.setDriverId("driver-1");
        accepted.setPickupLatitude(37.5);
        accepted.setPickupLongitude(-122.2);
        accepted.setPickupAddress("Pickup");
        accepted.setDropLatitude(37.6);
        accepted.setDropLongitude(-122.3);
        accepted.setDropAddress("Dropoff");
        accepted.setStatus(RideStatus.ACCEPTED);
        accepted.setMatchingExpiresAt(LocalDateTime.now().plusSeconds(30));
        accepted.setStartOtpHash("hashed-code");
        accepted.setOtpFailedAttempts(0);
        return accepted;
    }
}
