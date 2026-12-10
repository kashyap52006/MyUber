package com.rideshare.locationservice.service;

import com.rideshare.locationservice.dto.DriverLocationRequest;
import com.rideshare.locationservice.dto.NearByDriverResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

import java.util.ArrayList;
import java.util.List;
import java.time.Duration;

@Service
@Slf4j
@RequiredArgsConstructor
public class LocationService {

    private final RedisTemplate<String, String> redisTemplate;

    // Redis key for all driver locations
    private static final String DRIVER_GEO_KEY = "drivers:locations";
    private static final String DRIVER_ONLINE_KEY_PREFIX = "drivers:online:";
    private static final String DRIVER_LOCATION_FRESH_KEY_PREFIX = "drivers:location:fresh:";
    private static final Duration ONLINE_LEASE = Duration.ofSeconds(30);
    private static final Duration LOCATION_FRESHNESS = Duration.ofSeconds(15);

    public void setDriverOnline(String driverId) {
        redisTemplate.opsForGeo().remove(DRIVER_GEO_KEY, driverId);
        redisTemplate.delete(locationFreshnessKey(driverId));
        redisTemplate.opsForValue().set(onlineKey(driverId), "true", ONLINE_LEASE);
    }

    // The browser renews this lease with a location update every five seconds.
    public void updateDriverLocation(String driverId, DriverLocationRequest driverLocationRequest) {
        if (!"true".equals(redisTemplate.opsForValue().get(onlineKey(driverId)))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Driver is not online");
        }

        log.info("Updating location for driver: {}", driverId);

        // Always longitude (X) first and latitude (Y) second
        Point driverPoint = new Point(
                driverLocationRequest.longitude(),
                driverLocationRequest.latitude()
        );

        redisTemplate.opsForGeo().add(
                DRIVER_GEO_KEY,
                driverPoint,
                driverId
        );
        redisTemplate.opsForValue().set(locationFreshnessKey(driverId), "true", LOCATION_FRESHNESS);
        redisTemplate.opsForValue().set(onlineKey(driverId), "true", ONLINE_LEASE);

        log.info("Location updated for driver: {}", driverId);
    }

    // Find nearby drivers within radius (called by matching service on ride request)
    // Maps to Redis GEORADIUS / GEOSEARCH command
    public List<NearByDriverResponse> findNearByDrivers(double latitude, double longitude, double radiusInKm) {
        log.info("Finding drivers near lat: {}, long: {} within {} km radius", latitude, longitude, radiusInKm);

        Circle searchArea = new Circle(
                new Point(longitude, latitude),
                new Distance(radiusInKm, Metrics.KILOMETERS)
        );

        GeoResults<RedisGeoCommands.GeoLocation<String>> results =
                redisTemplate.opsForGeo().radius(
                        DRIVER_GEO_KEY,
                        searchArea,
                        RedisGeoCommands.GeoRadiusCommandArgs.newGeoRadiusArgs()
                                .includeCoordinates()
                                .includeDistance()
                                .sortAscending()
                );

        List<NearByDriverResponse> nearByDrivers = new ArrayList<>();

        if (results != null) {
            results.getContent().forEach(geoResult -> {
                RedisGeoCommands.GeoLocation<String> location = geoResult.getContent();
                String driverId = location.getName();
                if (isEligible(driverId)) {
                    nearByDrivers.add(new NearByDriverResponse(
                            driverId,
                            location.getPoint().getY(),
                            location.getPoint().getX(),
                            geoResult.getDistance().getValue()
                    ));
                }
            });
        }

        log.info("Found drivers nearby: {}", nearByDrivers.size());
        return nearByDrivers;
    }

    // Remove driver when they go offline
    // Maps to Redis ZREM command
    public void removeDriver(String driverId) {
        log.info("Removing driver: {}", driverId);
        redisTemplate.opsForGeo().remove(DRIVER_GEO_KEY, driverId);
        redisTemplate.delete(onlineKey(driverId));
        redisTemplate.delete(locationFreshnessKey(driverId));
    }

    private boolean isEligible(String driverId) {
        return "true".equals(redisTemplate.opsForValue().get(onlineKey(driverId)))
                && "true".equals(redisTemplate.opsForValue().get(locationFreshnessKey(driverId)));
    }

    private String onlineKey(String driverId) {
        return DRIVER_ONLINE_KEY_PREFIX + driverId;
    }

    private String locationFreshnessKey(String driverId) {
        return DRIVER_LOCATION_FRESH_KEY_PREFIX + driverId;
    }
}