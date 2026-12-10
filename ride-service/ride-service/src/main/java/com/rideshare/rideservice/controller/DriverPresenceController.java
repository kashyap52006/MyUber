package com.rideshare.rideservice.controller;

import com.rideshare.rideservice.client.LocationServiceClient;
import com.rideshare.rideservice.dto.DriverLocationUpdateRequest;
import com.rideshare.rideservice.model.UserAccount;
import com.rideshare.rideservice.model.UserRole;
import com.rideshare.rideservice.service.UserAccountService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/drivers/me")
public class DriverPresenceController {

    private final UserAccountService userAccountService;
    private final LocationServiceClient locationServiceClient;

    public DriverPresenceController(
            UserAccountService userAccountService,
            LocationServiceClient locationServiceClient
    ) {
        this.userAccountService = userAccountService;
        this.locationServiceClient = locationServiceClient;
    }

    @PostMapping("/online")
    public ResponseEntity<Void> goOnline(@AuthenticationPrincipal OidcUser principal) {
        UserAccount driver = userAccountService.requireRole(principal, UserRole.DRIVER);
        locationServiceClient.setOnline(driver.getId().toString());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/location")
    public ResponseEntity<Void> updateLocation(
            @AuthenticationPrincipal OidcUser principal,
            @Valid @RequestBody DriverLocationUpdateRequest request
    ) {
        UserAccount driver = userAccountService.requireRole(principal, UserRole.DRIVER);
        locationServiceClient.updateLocation(driver.getId().toString(), request);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/online")
    public ResponseEntity<Void> goOffline(@AuthenticationPrincipal OidcUser principal) {
        UserAccount driver = userAccountService.requireRole(principal, UserRole.DRIVER);
        locationServiceClient.setOffline(driver.getId().toString());
        return ResponseEntity.noContent().build();
    }
}
