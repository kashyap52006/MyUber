package com.rideshare.rideservice.service;

import com.rideshare.rideservice.dto.RideOfferResponse;
import com.rideshare.rideservice.dto.RideRequest;
import com.rideshare.rideservice.dto.RideResponse;
import com.rideshare.rideservice.dto.RideUpdateNotification;
import com.rideshare.rideservice.event.DriverOffer;
import com.rideshare.rideservice.event.RideDispatchEvent;
import com.rideshare.rideservice.event.RideRequestedEvent;
import com.rideshare.rideservice.model.Ride;
import com.rideshare.rideservice.model.RideOffer;
import com.rideshare.rideservice.model.RideOfferStatus;
import com.rideshare.rideservice.model.RideStatus;
import com.rideshare.rideservice.model.UserRole;
import com.rideshare.rideservice.repository.RideOfferRepository;
import com.rideshare.rideservice.repository.RideRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

@Service
@Slf4j
public class RideService {

    private static final String RIDE_REQUESTED_TOPIC = "ride.requested";
    private static final int MATCHING_WINDOW_SECONDS = 30;
    private static final int DISPATCH_FAILSAFE_SECONDS = 30;
    private static final int MAX_OTP_ATTEMPTS = 5;

    private final RideRepository rideRepository;
    private final RideOfferRepository rideOfferRepository;
    private final KafkaTemplate<String, RideRequestedEvent> kafkaTemplate;
    private final PasswordEncoder passwordEncoder;
    private final RideEventStreamService rideEventStreamService;
    private final SecureRandom secureRandom = new SecureRandom();

    public RideService(
            RideRepository rideRepository,
            RideOfferRepository rideOfferRepository,
            KafkaTemplate<String, RideRequestedEvent> kafkaTemplate,
            PasswordEncoder passwordEncoder,
            RideEventStreamService rideEventStreamService
    ) {
        this.rideRepository = rideRepository;
        this.rideOfferRepository = rideOfferRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.passwordEncoder = passwordEncoder;
        this.rideEventStreamService = rideEventStreamService;
    }

    private LocalDateTime matchingDeadline(Ride ride) {
        if (ride.getMatchingExpiresAt() != null) {
            return ride.getMatchingExpiresAt();
        }
        return ride.getCreatedAt().plusSeconds(
                MATCHING_WINDOW_SECONDS + DISPATCH_FAILSAFE_SECONDS
        );
    }

    @Transactional
    public RideResponse requestRide(RideRequest request, String riderId) {
        LocalDateTime requestedAt = LocalDateTime.now();
        Ride ride = new Ride();
        ride.setRiderId(riderId);
        ride.setPickupLatitude(request.getPickupLatitude());
        ride.setPickupLongitude(request.getPickupLongitude());
        ride.setPickupAddress(request.getPickupAddress());
        ride.setDropLatitude(request.getDropLatitude());
        ride.setDropLongitude(request.getDropLongitude());
        ride.setDropAddress(request.getDropAddress());
        ride.setStatus(RideStatus.MATCHING);
        ride.setOtpFailedAttempts(0);
        ride.setEstimatedFare(calculateEstimateFare(request));

        Ride savedRide = rideRepository.save(ride);
        RideRequestedEvent event = new RideRequestedEvent(
                savedRide.getId(),
                riderId,
                savedRide.getPickupLatitude(),
                savedRide.getPickupLongitude(),
                savedRide.getPickupAddress(),
                savedRide.getDropLatitude(),
                savedRide.getDropLongitude(),
                savedRide.getDropAddress()
        );
        afterCommit(() -> kafkaTemplate.send(RIDE_REQUESTED_TOPIC, savedRide.getId(), event)
                .whenComplete((result, error) -> {
                    if (error != null) {
                        log.error("Failed to publish ride request {}", savedRide.getId(), error);
                    } else {
                        log.info("Published ride request {}", savedRide.getId());
                    }
                }));
        return mapToResponse(savedRide);
    }

    @Transactional
    public void processDispatch(RideDispatchEvent event) {
        Ride ride = getRide(event.rideId());
        if (ride.getStatus() != RideStatus.MATCHING) {
            return;
        }
        if (ride.getMatchingExpiresAt() != null
                && !LocalDateTime.now().isBefore(ride.getMatchingExpiresAt())) {
            markNoDriverAvailable(ride);
            return;
        }
        if (event.offers() == null || event.offers().isEmpty()) {
            markNoDriverAvailable(ride);
            return;
        }

        List<RideOffer> newOffers = new ArrayList<>();
        LocalDateTime offeredAt = LocalDateTime.now();
        for (DriverOffer driverOffer : event.offers()) {
            if (rideOfferRepository.findByRideIdAndDriverId(
                    ride.getId(),
                    driverOffer.driverId()
            ).isEmpty()) {
                newOffers.add(new RideOffer(
                        ride.getId(),
                        driverOffer.driverId(),
                        driverOffer.distanceToPickupKm(),
                        offeredAt
                ));
            }
        }

        if (newOffers.isEmpty()) {
            return;
        }
        if (ride.getMatchingExpiresAt() == null) {
            ride.setMatchingExpiresAt(offeredAt.plusSeconds(MATCHING_WINDOW_SECONDS));
            rideRepository.save(ride);
        }
        rideOfferRepository.saveAll(newOffers);
        afterCommit(() -> newOffers.forEach(offer ->
                rideEventStreamService.sendOffer(
                        offer.getDriverId(),
                        toOfferResponse(ride, offer)
                )
        ));
    }

    @Transactional
    public List<RideOfferResponse> getPendingOffers(String driverId) {
        LocalDateTime now = LocalDateTime.now();
        return rideOfferRepository.findByDriverIdAndStatusOrderByOfferedAtDesc(
                        driverId,
                        RideOfferStatus.PENDING
                ).stream()
                .filter(offer -> {
                    Ride ride = rideRepository.findById(offer.getRideId()).orElse(null);
                    return ride != null
                            && ride.getStatus() == RideStatus.MATCHING
                            && ride.getMatchingExpiresAt() != null
                            && ride.getMatchingExpiresAt().isAfter(now);
                })
                .map(offer -> toOfferResponse(getRide(offer.getRideId()), offer))
                .toList();
    }

    @Transactional
    public RideResponse acceptOffer(String rideId, String driverId) {
        Ride ride = getRide(rideId);
        RideOffer offer = rideOfferRepository.findByRideIdAndDriverId(rideId, driverId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "This ride was not offered to this driver"
                ));

        if (ride.getStatus() == RideStatus.ACCEPTED && driverId.equals(ride.getDriverId())) {
            return mapToResponse(ride);
        }
        if (offer.getStatus() != RideOfferStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This offer is no longer available");
        }

        String otp = String.format(Locale.ROOT, "%06d", secureRandom.nextInt(1_000_000));
        int claimed = rideRepository.claimRide(
                rideId,
                driverId,
                passwordEncoder.encode(otp),
                LocalDateTime.now(),
                LocalDateTime.now().minusSeconds(MATCHING_WINDOW_SECONDS),
                RideStatus.MATCHING,
                RideStatus.ACCEPTED
        );
        if (claimed == 0) {
            expireOffers(rideId);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This ride is no longer available");
        }

        offer.setStatus(RideOfferStatus.ACCEPTED);
        rideOfferRepository.save(offer);
        List<RideOffer> offers = rideOfferRepository.findByRideId(rideId);
        offers.stream()
                .filter(other -> !other.getDriverId().equals(driverId)
                        && other.getStatus() == RideOfferStatus.PENDING)
                .forEach(other -> other.setStatus(RideOfferStatus.EXPIRED));
        rideOfferRepository.saveAll(offers);

        Ride acceptedRide = getRide(rideId);
        RideResponse response = mapToResponse(acceptedRide);
        afterCommit(() -> {
            rideEventStreamService.sendRideUpdate(
                    acceptedRide.getRiderId(),
                    new RideUpdateNotification(response, otp)
            );
            offers.stream()
                    .filter(other -> !other.getDriverId().equals(driverId))
                    .forEach(other -> rideEventStreamService.sendOfferClosed(
                            other.getDriverId(),
                            rideId
                    ));
        });
        return response;
    }

    @Transactional
    public void declineOffer(String rideId, String driverId) {
        RideOffer offer = rideOfferRepository.findByRideIdAndDriverId(rideId, driverId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "This ride was not offered to this driver"
                ));
        if (offer.getStatus() != RideOfferStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This offer is no longer available");
        }

        Ride ride = getRide(rideId);
        if (ride.getStatus() != RideStatus.MATCHING
                || ride.getMatchingExpiresAt() == null
                || !ride.getMatchingExpiresAt().isAfter(LocalDateTime.now())) {
            expireOffers(rideId);
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This offer has expired");
        }

        offer.setStatus(RideOfferStatus.DECLINED);
        rideOfferRepository.save(offer);
        if (rideOfferRepository.countByRideIdAndStatus(rideId, RideOfferStatus.PENDING) == 0) {
            markNoDriverAvailable(ride);
        }
    }

    @Transactional
    public RideResponse getRideById(String rideId, String userId, UserRole role) {
        Ride ride = getRide(rideId);
        boolean isRider = role == UserRole.RIDER && ride.getRiderId().equals(userId);
        boolean isAssignedDriver = role == UserRole.DRIVER && userId.equals(ride.getDriverId());
        if (!isRider && !isAssignedDriver) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot view this ride");
        }
        return mapToResponse(ride);
    }

    @Transactional
    public List<RideResponse> getRidesByRider(String riderId) {
        return rideRepository.findByRiderIdOrderByCreatedAtDesc(riderId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    @Transactional(noRollbackFor = InvalidStartCodeException.class)
    public RideResponse startRide(String rideId, String driverId, String otp) {
        Ride ride = getRide(rideId);
        if (ride.getStatus() != RideStatus.ACCEPTED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Ride cannot be started in its current state"
            );
        }
        if (!driverId.equals(ride.getDriverId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the assigned driver can start this ride");
        }
        if (ride.getStartOtpHash() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This ride has no start code");
        }
        if (ride.getOtpFailedAttempts() >= MAX_OTP_ATTEMPTS) {
            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "The maximum number of start-code attempts has been reached"
            );
        }
        if (!passwordEncoder.matches(otp, ride.getStartOtpHash())) {
            rideRepository.incrementOtpFailedAttempts(
                    rideId,
                    RideStatus.ACCEPTED,
                    MAX_OTP_ATTEMPTS
            );
            throw new InvalidStartCodeException(
                    "Incorrect start code. " + (MAX_OTP_ATTEMPTS - ride.getOtpFailedAttempts() - 1)
                            + " attempts remaining"
            );
        }

        ride.setStatus(RideStatus.RIDE_STARTED);
        ride.setStartedAt(LocalDateTime.now());
        rideRepository.save(ride);
        RideResponse response = mapToResponse(ride);
        afterCommit(() -> rideEventStreamService.sendRideUpdate(
                ride.getRiderId(),
                new RideUpdateNotification(response, null)
        ));
        return response;
    }

    @Transactional
    public RideResponse completeRide(String rideId, String riderId) {
        Ride ride = getRide(rideId);
        requireRiderOwner(ride, riderId);
        if (ride.getStatus() != RideStatus.RIDE_STARTED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only a started ride can be completed");
        }
        ride.setStatus(RideStatus.COMPLETED);
        ride.setCompletedAt(LocalDateTime.now());
        ride.setActualFare(ride.getEstimatedFare());
        RideResponse response = mapToResponse(rideRepository.save(ride));
        afterCommit(() -> {
            rideEventStreamService.sendRideUpdate(ride.getRiderId(), new RideUpdateNotification(response, null));
            if (ride.getDriverId() != null) {
                rideEventStreamService.sendOfferClosed(ride.getDriverId(), rideId);
            }
        });
        return response;
    }

    @Transactional
    public RideResponse cancelRide(String rideId, String riderId) {
        Ride ride = getRide(rideId);
        requireRiderOwner(ride, riderId);
        if (ride.getStatus() == RideStatus.COMPLETED
                || ride.getStatus() == RideStatus.CANCELLED
                || ride.getStatus() == RideStatus.NO_DRIVER_AVAILABLE
                || ride.getStatus() == RideStatus.RIDE_STARTED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This ride can no longer be cancelled");
        }
        ride.setStatus(RideStatus.CANCELLED);
        expireOffers(rideId);
        RideResponse response = mapToResponse(rideRepository.save(ride));
        afterCommit(() -> rideEventStreamService.sendRideUpdate(
                ride.getRiderId(),
                new RideUpdateNotification(response, null)
        ));
        return response;
    }

    @Scheduled(fixedDelay = 1000)
    @Transactional
    public void expireUnansweredRides() {
        LocalDateTime now = LocalDateTime.now();
        List<Ride> expiredRides = rideRepository.findExpiredMatchingRides(
                RideStatus.MATCHING,
                now,
                now.minusSeconds(MATCHING_WINDOW_SECONDS + DISPATCH_FAILSAFE_SECONDS)
        );
        for (Ride ride : expiredRides) {
            markNoDriverAvailable(ride);
        }
    }

    private void markNoDriverAvailable(Ride ride) {
        int changed = rideRepository.markNoDriverAvailable(
                ride.getId(),
                RideStatus.MATCHING,
                RideStatus.NO_DRIVER_AVAILABLE
        );
        if (changed == 0) {
            return;
        }
        expireOffers(ride.getId());
        RideResponse response = mapToResponse(getRide(ride.getId()));
        afterCommit(() -> rideEventStreamService.sendRideUpdate(
                ride.getRiderId(),
                new RideUpdateNotification(response, null)
        ));
    }

    private void expireOffers(String rideId) {
        List<RideOffer> offers = rideOfferRepository.findByRideId(rideId);
        offers.stream()
                .filter(offer -> offer.getStatus() == RideOfferStatus.PENDING)
                .forEach(offer -> offer.setStatus(RideOfferStatus.EXPIRED));
        rideOfferRepository.saveAll(offers);
        afterCommit(() -> offers.forEach(offer ->
                rideEventStreamService.sendOfferClosed(offer.getDriverId(), rideId)
        ));
    }

    private Ride getRide(String rideId) {
        return rideRepository.findById(rideId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Ride not found"));
    }

    private void requireRiderOwner(Ride ride, String riderId) {
        if (!ride.getRiderId().equals(riderId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the rider who requested this ride can do that");
        }
    }

    private RideOfferResponse toOfferResponse(Ride ride, RideOffer offer) {
        return new RideOfferResponse(
                ride.getId(),
                ride.getPickupLatitude(),
                ride.getPickupLongitude(),
                ride.getPickupAddress(),
                ride.getDropLatitude(),
                ride.getDropLongitude(),
                ride.getDropAddress(),
                offer.getDistanceToPickupKm(),
                matchingDeadline(ride)
        );
    }

    private double calculateEstimateFare(RideRequest request) {
        double lat1 = Math.toRadians(request.getPickupLatitude());
        double lat2 = Math.toRadians(request.getDropLatitude());
        double lon1 = Math.toRadians(request.getPickupLongitude());
        double lon2 = Math.toRadians(request.getDropLongitude());

        double dLat = lat2 - lat1;
        double dLon = lon2 - lon1;
        double a = Math.pow(Math.sin(dLat / 2), 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.pow(Math.sin(dLon / 2), 2);
        double distanceKm = 6371 * 2 * Math.asin(Math.sqrt(a));
        return Math.round((50 + (distanceKm * 12)) * 100.0) / 100.0;
    }

    private RideResponse mapToResponse(Ride ride) {
        RideResponse response = new RideResponse();
        response.setId(ride.getId());
        response.setRiderId(ride.getRiderId());
        response.setDriverId(ride.getDriverId());
        response.setPickupLatitude(ride.getPickupLatitude());
        response.setPickupLongitude(ride.getPickupLongitude());
        response.setPickupAddress(ride.getPickupAddress());
        response.setDropLatitude(ride.getDropLatitude());
        response.setDropLongitude(ride.getDropLongitude());
        response.setDropAddress(ride.getDropAddress());
        response.setStatus(ride.getStatus());
        response.setEstimatedFare(ride.getEstimatedFare());
        response.setActualFare(ride.getActualFare());
        response.setCreatedAt(ride.getCreatedAt());
        response.setUpdatedAt(ride.getUpdatedAt());
        response.setStartedAt(ride.getStartedAt());
        response.setCompletedAt(ride.getCompletedAt());
        return response;
    }

    private void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }
}
