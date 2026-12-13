package com.rideshare.rideservice.controller;

import com.rideshare.rideservice.dto.RideRequest;
import com.rideshare.rideservice.dto.RideResponse;
import com.rideshare.rideservice.dto.StartRideRequest;
import com.rideshare.rideservice.model.UserAccount;
import com.rideshare.rideservice.model.UserRole;
import com.rideshare.rideservice.service.RideService;
import com.rideshare.rideservice.service.UserAccountService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/rides")
@Slf4j
@RequiredArgsConstructor
public class RideController {

    private final RideService rideService;
    private final UserAccountService userAccountService;

    @PostMapping("/request")
    public ResponseEntity<RideResponse> requestRide(
            @AuthenticationPrincipal OidcUser principal,
            @Valid @RequestBody RideRequest rideRequest
    ) {
        UserAccount rider = userAccountService.requireRole(principal, UserRole.RIDER);
        log.info("Ride request received from rider {}", rider.getId());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(rideService.requestRide(rideRequest, rider.getId().toString()));
    }

    @GetMapping("/mine")
    public ResponseEntity<List<RideResponse>> getMyRides(
            @AuthenticationPrincipal OidcUser principal
    ) {
        UserAccount rider = userAccountService.requireRole(principal, UserRole.RIDER);
        return ResponseEntity.ok(rideService.getRidesByRider(rider.getId().toString()));
    }

    @GetMapping("/{rideId}")
    public ResponseEntity<RideResponse> getRideById(
            @AuthenticationPrincipal OidcUser principal,
            @PathVariable String rideId
    ) {
        UserAccount user = userAccountService.getOrCreate(principal);
        return ResponseEntity.ok(rideService.getRideById(
                rideId,
                user.getId().toString(),
                requireSelectedRole(user.getRole())
        ));
    }

    @PostMapping("/{rideId}/accept")
    public ResponseEntity<RideResponse> acceptOffer(
            @AuthenticationPrincipal OidcUser principal,
            @PathVariable String rideId
    ) {
        UserAccount driver = userAccountService.requireRole(principal, UserRole.DRIVER);
        return ResponseEntity.ok(rideService.acceptOffer(rideId, driver.getId().toString()));
    }

    @PostMapping("/{rideId}/decline")
    public ResponseEntity<Void> declineOffer(
            @AuthenticationPrincipal OidcUser principal,
            @PathVariable String rideId
    ) {
        UserAccount driver = userAccountService.requireRole(principal, UserRole.DRIVER);
        rideService.declineOffer(rideId, driver.getId().toString());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{rideId}/start")
    public ResponseEntity<RideResponse> startRide(
            @AuthenticationPrincipal OidcUser principal,
            @PathVariable String rideId,
            @Valid @RequestBody StartRideRequest request
    ) {
        UserAccount driver = userAccountService.requireRole(principal, UserRole.DRIVER);
        return ResponseEntity.ok(rideService.startRide(
                rideId,
                driver.getId().toString(),
                request.otp()
        ));
    }

    @PostMapping("/{rideId}/complete")
    public ResponseEntity<RideResponse> completeRide(
            @AuthenticationPrincipal OidcUser principal,
            @PathVariable String rideId
    ) {
        UserAccount rider = userAccountService.requireRole(principal, UserRole.RIDER);
        return ResponseEntity.ok(rideService.completeRide(rideId, rider.getId().toString()));
    }

    @PostMapping("/{rideId}/cancel")
    public ResponseEntity<RideResponse> cancelRide(
            @AuthenticationPrincipal OidcUser principal,
            @PathVariable String rideId
    ) {
        UserAccount rider = userAccountService.requireRole(principal, UserRole.RIDER);
        return ResponseEntity.ok(rideService.cancelRide(rideId, rider.getId().toString()));
    }

    private UserRole requireSelectedRole(UserRole role) {
        if (role == null) {
            throw new org.springframework.web.server.ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Choose a Rider or Driver role first"
            );
        }
        return role;
    }
}
