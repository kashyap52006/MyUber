package com.rideshare.locationservice.controller;

import com.rideshare.locationservice.dto.DriverLocationRequest;
import com.rideshare.locationservice.dto.NearByDriverResponse;
import com.rideshare.locationservice.service.LocationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/locations")
@Slf4j
@RequiredArgsConstructor
public class LocationController {
    private final LocationService locationService;

    @PutMapping("/drivers/{driverId}/online")
    public ResponseEntity<Void> setDriverOnline(@PathVariable String driverId) {
        locationService.setDriverOnline(driverId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/drivers/{driverId}/location")
    public ResponseEntity<Void> updateDriverLocation(
            @PathVariable String driverId,
            @Valid @RequestBody DriverLocationRequest driverLocationRequest
    ) {
        locationService.updateDriverLocation(driverId, driverLocationRequest);
        return ResponseEntity.noContent().build();
    }

    // Matching send when ride is requested
    @GetMapping("/drivers/nearby")
    public ResponseEntity<List<NearByDriverResponse>> getNearByDrivers(
            @RequestParam double latitude,
            @RequestParam double longitude,
            @RequestParam (defaultValue = "5.0") double radius
    ){
        return ResponseEntity.ok(locationService.findNearByDrivers(latitude, longitude, radius));
    }

    @DeleteMapping("/drivers/{driverId}")
    public ResponseEntity<Void> removeDriver(@PathVariable String driverId) {
        locationService.removeDriver(driverId);
        return ResponseEntity.noContent().build();
    }
}
