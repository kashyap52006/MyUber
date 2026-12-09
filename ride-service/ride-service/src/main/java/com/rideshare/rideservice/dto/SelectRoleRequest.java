package com.rideshare.rideservice.dto;

import com.rideshare.rideservice.model.UserRole;
import jakarta.validation.constraints.NotNull;

public record SelectRoleRequest(@NotNull UserRole role) {
}
