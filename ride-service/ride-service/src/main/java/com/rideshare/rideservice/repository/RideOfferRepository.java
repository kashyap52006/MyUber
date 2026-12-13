package com.rideshare.rideservice.repository;

import com.rideshare.rideservice.model.RideOffer;
import com.rideshare.rideservice.model.RideOfferStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RideOfferRepository extends JpaRepository<RideOffer, Long> {

    Optional<RideOffer> findByRideIdAndDriverId(String rideId, String driverId);

    List<RideOffer> findByRideId(String rideId);

    List<RideOffer> findByDriverIdAndStatusOrderByOfferedAtDesc(
            String driverId,
            RideOfferStatus status
    );

    long countByRideIdAndStatus(String rideId, RideOfferStatus status);
}
