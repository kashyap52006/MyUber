package com.rideshare.rideservice.repository;

import com.rideshare.rideservice.model.Ride;
import com.rideshare.rideservice.model.RideStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface RideRepository extends JpaRepository<Ride, String> {

    List<Ride> findByRiderIdOrderByCreatedAtDesc(String riderId);

    @Query("""
            select ride from Ride ride
            where ride.status = :status
              and (
                  ride.matchingExpiresAt <= :deadline
                  or (ride.matchingExpiresAt is null and ride.createdAt <= :legacyDeadline)
              )
            """)
    List<Ride> findExpiredMatchingRides(
            @Param("status") RideStatus status,
            @Param("deadline") LocalDateTime deadline,
            @Param("legacyDeadline") LocalDateTime legacyDeadline
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Ride ride
            set ride.driverId = :driverId,
                ride.status = :accepted,
                ride.startOtpHash = :otpHash,
                ride.otpFailedAttempts = 0
            where ride.id = :rideId
              and ride.status = :matching
              and (
                  ride.matchingExpiresAt > :now
                  or (
                      ride.matchingExpiresAt is null
                      and ride.createdAt > :legacyDeadline
                  )
              )
            """)
    int claimRide(
            @Param("rideId") String rideId,
            @Param("driverId") String driverId,
            @Param("otpHash") String otpHash,
            @Param("now") LocalDateTime now,
            @Param("legacyDeadline") LocalDateTime legacyDeadline,
            @Param("matching") RideStatus matching,
            @Param("accepted") RideStatus accepted
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Ride ride
            set ride.otpFailedAttempts = ride.otpFailedAttempts + 1
            where ride.id = :rideId
              and ride.status = :accepted
              and ride.otpFailedAttempts < :maxAttempts
            """)
    int incrementOtpFailedAttempts(
            @Param("rideId") String rideId,
            @Param("accepted") RideStatus accepted,
            @Param("maxAttempts") int maxAttempts
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Ride ride
            set ride.status = :noDriverAvailable
            where ride.id = :rideId
              and ride.status = :matching
            """)
    int markNoDriverAvailable(
            @Param("rideId") String rideId,
            @Param("matching") RideStatus matching,
            @Param("noDriverAvailable") RideStatus noDriverAvailable
    );
}
