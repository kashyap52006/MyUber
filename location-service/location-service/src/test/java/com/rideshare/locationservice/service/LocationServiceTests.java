package com.rideshare.locationservice.service;

import com.rideshare.locationservice.dto.DriverLocationRequest;
import com.rideshare.locationservice.dto.NearByDriverResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.GeoOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.web.server.ResponseStatusException;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LocationServiceTests {

    @Mock
    private RedisTemplate<String, String> redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private GeoOperations<String, String> geoOperations;

    @InjectMocks
    private LocationService locationService;

    @Test
    void onlineClearsOldCoordinatesAndStartsTheAvailabilityLease() {
        when(redisTemplate.opsForGeo()).thenReturn(geoOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);

        locationService.setDriverOnline("driver-1");

        verify(geoOperations).remove("drivers:locations", "driver-1");
        verify(redisTemplate).delete("drivers:location:fresh:driver-1");
        verify(valueOperations).set("drivers:online:driver-1", "true", Duration.ofSeconds(30));
    }

    @Test
    void locationUpdateRequiresOnlineStatusAndRenewsSeparateLeases() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(redisTemplate.opsForGeo()).thenReturn(geoOperations);
        when(valueOperations.get("drivers:online:driver-1")).thenReturn("true");

        locationService.updateDriverLocation("driver-1", new DriverLocationRequest(37.5, -122.2));

        verify(geoOperations).add("drivers:locations", new Point(-122.2, 37.5), "driver-1");
        verify(valueOperations).set(
                "drivers:location:fresh:driver-1",
                "true",
                Duration.ofSeconds(15)
        );
        verify(valueOperations).set("drivers:online:driver-1", "true", Duration.ofSeconds(30));
    }

    @Test
    void locationUpdateIsRejectedWhenTheOnlineLeaseHasExpired() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get("drivers:online:driver-1")).thenReturn(null);

        assertThatThrownBy(() -> locationService.updateDriverLocation(
                "driver-1",
                new DriverLocationRequest(37.5, -122.2)
        )).isInstanceOf(ResponseStatusException.class);

        verify(redisTemplate, never()).opsForGeo();
    }

    @Test
    void nearbySearchOnlyReturnsDriversWithBothUnexpiredLeases() {
        when(redisTemplate.opsForGeo()).thenReturn(geoOperations);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        GeoResults<RedisGeoCommands.GeoLocation<String>> results = new GeoResults<>(List.of(
                new GeoResult<>(
                        new RedisGeoCommands.GeoLocation<>("fresh-driver", new Point(-122.2, 37.5)),
                        new Distance(1, Metrics.KILOMETERS)
                ),
                new GeoResult<>(
                        new RedisGeoCommands.GeoLocation<>("stale-driver", new Point(-122.3, 37.6)),
                        new Distance(2, Metrics.KILOMETERS)
                )
        ));
        when(geoOperations.radius(
                eq("drivers:locations"),
                any(),
                any(RedisGeoCommands.GeoRadiusCommandArgs.class)
        )).thenReturn(results);
        when(valueOperations.get("drivers:online:fresh-driver")).thenReturn("true");
        when(valueOperations.get("drivers:location:fresh:fresh-driver")).thenReturn("true");
        when(valueOperations.get("drivers:online:stale-driver")).thenReturn("true");
        when(valueOperations.get("drivers:location:fresh:stale-driver")).thenReturn(null);

        List<NearByDriverResponse> nearby = locationService.findNearByDrivers(37.5, -122.2, 5);

        assertThat(nearby)
                .extracting(NearByDriverResponse::getDriverId)
                .containsExactly("fresh-driver");
    }

    @Test
    void goingOfflineRemovesTheCoordinateAndBothLeaseKeys() {
        when(redisTemplate.opsForGeo()).thenReturn(geoOperations);

        locationService.removeDriver("driver-1");

        verify(geoOperations).remove("drivers:locations", "driver-1");
        verify(redisTemplate).delete("drivers:online:driver-1");
        verify(redisTemplate).delete("drivers:location:fresh:driver-1");
    }
}
