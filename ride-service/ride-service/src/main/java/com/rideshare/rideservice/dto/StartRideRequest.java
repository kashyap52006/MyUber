package com.rideshare.rideservice.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.NotNull;

public record StartRideRequest(
        @NotNull(message = "Start code is required")
        @Pattern(regexp = "\\d{6}", message = "Start code must contain six digits")
        String otp
) {
}
