package com.rideshare.rideservice.dto;

import com.rideshare.rideservice.model.UserRole;

public record AuthUserResponse(Long id, String email, String displayName, UserRole role) {
}
