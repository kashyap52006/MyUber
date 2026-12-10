package com.rideshare.rideservice.controller;

import com.rideshare.rideservice.dto.AuthUserResponse;
import com.rideshare.rideservice.dto.SelectRoleRequest;
import com.rideshare.rideservice.model.UserAccount;
import com.rideshare.rideservice.service.UserAccountService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserAccountService userAccountService;

    @GetMapping("/me")
    public ResponseEntity<AuthUserResponse> currentUser(
            @AuthenticationPrincipal OidcUser principal
    ) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        return ResponseEntity.ok(toResponse(userAccountService.getOrCreate(principal)));
    }

    @PutMapping("/role")
    public AuthUserResponse selectRole(
            @AuthenticationPrincipal OidcUser principal,
            @Valid @RequestBody SelectRoleRequest request
    ) {
        return toResponse(userAccountService.selectRole(principal, request.role()));
    }

    private AuthUserResponse toResponse(UserAccount user) {
        return new AuthUserResponse(
                user.getId(),
                user.getEmail(),
                user.getDisplayName(),
                user.getRole()
        );
    }
}
