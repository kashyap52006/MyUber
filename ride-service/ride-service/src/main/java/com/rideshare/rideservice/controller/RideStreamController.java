package com.rideshare.rideservice.controller;

import com.rideshare.rideservice.model.UserAccount;
import com.rideshare.rideservice.model.UserRole;
import com.rideshare.rideservice.service.RideEventStreamService;
import com.rideshare.rideservice.service.UserAccountService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequiredArgsConstructor
public class RideStreamController {

    private final UserAccountService userAccountService;
    private final RideEventStreamService rideEventStreamService;

    @GetMapping("/api/v1/drivers/me/offers/stream")
    public SseEmitter driverOffers(
            @AuthenticationPrincipal OidcUser principal
    ) {
        UserAccount driver = userAccountService.requireRole(principal, UserRole.DRIVER);
        return rideEventStreamService.subscribe("driver:" + driver.getId());
    }

    @GetMapping("/api/v1/riders/me/rides/stream")
    public SseEmitter riderRideUpdates(
            @AuthenticationPrincipal OidcUser principal
    ) {
        UserAccount rider = userAccountService.requireRole(principal, UserRole.RIDER);
        return rideEventStreamService.subscribe("rider:" + rider.getId());
    }
}
