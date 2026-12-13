package com.rideshare.rideservice.controller;

import com.rideshare.rideservice.dto.RideOfferResponse;
import com.rideshare.rideservice.model.UserAccount;
import com.rideshare.rideservice.model.UserRole;
import com.rideshare.rideservice.service.RideService;
import com.rideshare.rideservice.service.UserAccountService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/drivers/me/offers")
@RequiredArgsConstructor
public class RideOfferController {

    private final UserAccountService userAccountService;
    private final RideService rideService;

    @GetMapping
    public ResponseEntity<List<RideOfferResponse>> getPendingOffers(
            @AuthenticationPrincipal OidcUser principal
    ) {
        UserAccount driver = userAccountService.requireRole(principal, UserRole.DRIVER);
        return ResponseEntity.ok(rideService.getPendingOffers(driver.getId().toString()));
    }
}
