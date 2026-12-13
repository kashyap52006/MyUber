package com.rideshare.rideservice.repository;

import com.rideshare.rideservice.model.Ride;
import com.rideshare.rideservice.model.RideStatus;
import com.rideshare.rideservice.service.InvalidStartCodeException;
import com.rideshare.rideservice.service.RideService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class RideRepositoryDispatchTests {

    @Autowired
    private RideRepository rideRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private RideService rideService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private Ride ride;

    @BeforeEach
    void setUp() {
        ride = new Ride();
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
        ride = rideRepository.saveAndFlush(ride);
    }

    @Test
    void onlyOneDriverCanClaimTheSameMatchingRide() {
        LocalDateTime now = LocalDateTime.now();

        int firstClaim = rideRepository.claimRide(
                ride.getId(),
                "driver-1",
                "hash-1",
                now,
                now.minusSeconds(30),
                RideStatus.MATCHING,
                RideStatus.ACCEPTED
        );
        int secondClaim = rideRepository.claimRide(
                ride.getId(),
                "driver-2",
                "hash-2",
                now,
                now.minusSeconds(30),
                RideStatus.MATCHING,
                RideStatus.ACCEPTED
        );

        assertThat(firstClaim).isEqualTo(1);
        assertThat(secondClaim).isZero();
        Ride claimed = rideRepository.findById(ride.getId()).orElseThrow();
        assertThat(claimed.getStatus()).isEqualTo(RideStatus.ACCEPTED);
        assertThat(claimed.getDriverId()).isEqualTo("driver-1");
        assertThat(claimed.getStartOtpHash()).isEqualTo("hash-1");
    }

    @Test
    void rideCannotBeClaimedAfterTheMatchingDeadline() {
        int claimed = rideRepository.claimRide(
                ride.getId(),
                "driver-1",
                "hash",
                ride.getMatchingExpiresAt().plusSeconds(1),
                ride.getMatchingExpiresAt().minusSeconds(30),
                RideStatus.MATCHING,
                RideStatus.ACCEPTED
        );

        assertThat(claimed).isZero();
    }

    @Test
    void startCodeAttemptsStopAtTheConfiguredMaximum() {
        rideRepository.claimRide(
                ride.getId(),
                "driver-1",
                "hash",
                LocalDateTime.now(),
                LocalDateTime.now().minusSeconds(30),
                RideStatus.MATCHING,
                RideStatus.ACCEPTED
        );

        for (int attempt = 0; attempt < 5; attempt++) {
            assertThat(rideRepository.incrementOtpFailedAttempts(
                    ride.getId(),
                    RideStatus.ACCEPTED,
                    5
            )).isEqualTo(1);
        }
        assertThat(rideRepository.incrementOtpFailedAttempts(
                ride.getId(),
                RideStatus.ACCEPTED,
                5
        )).isZero();
        assertThat(rideRepository.findById(ride.getId()).orElseThrow().getOtpFailedAttempts())
                .isEqualTo(5);
    }

    @Test
    void legacyMatchingRideWithoutDeadlineCanStillBeExpiredFromCreatedAt() {
        ride.setMatchingExpiresAt(null);
        rideRepository.saveAndFlush(ride);
        entityManager.createNativeQuery("update rides set created_at = ? where id = ?")
                .setParameter(1, LocalDateTime.now().minusSeconds(70))
                .setParameter(2, ride.getId())
                .executeUpdate();

        LocalDateTime now = LocalDateTime.now();
        assertThat(rideRepository.findExpiredMatchingRides(
                RideStatus.MATCHING,
                now,
                now.minusSeconds(60)
        )).extracting(Ride::getId).containsExactly(ride.getId());
    }

    @Test
    void incorrectStartCodeAttemptIsCommittedEvenWhenRequestReturnsAnError() {
        rideRepository.claimRide(
                ride.getId(),
                "driver-1",
                passwordEncoder.encode("123456"),
                LocalDateTime.now(),
                LocalDateTime.now().minusSeconds(30),
                RideStatus.MATCHING,
                RideStatus.ACCEPTED
        );

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                rideService.startRide(ride.getId(), "driver-1", "654321")
        ).isInstanceOf(InvalidStartCodeException.class);

        assertThat(rideRepository.findById(ride.getId()).orElseThrow().getOtpFailedAttempts())
                .isEqualTo(1);
    }
}
