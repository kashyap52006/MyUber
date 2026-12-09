package com.rideshare.matchingservice.client;

import com.rideshare.matchingservice.dto.NearByDriverResponse;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Objects;

@Component
public class LocationServiceClient {

    private static final String NEARBY_DRIVERS_PATH = "/api/v1/locations/drivers/nearby";

    private final RestClient restClient;

    public LocationServiceClient(RestClient restClient) {
        this.restClient = restClient;
    }

    public List<NearByDriverResponse> getNearByDrivers(
            double latitude,
            double longitude,
            double radius
    ) {
        List<NearByDriverResponse> drivers = restClient.get()
                .uri(uriBuilder -> uriBuilder
                        .path(NEARBY_DRIVERS_PATH)
                        .queryParam("latitude", latitude)
                        .queryParam("longitude", longitude)
                        .queryParam("radius", radius)
                        .build())
                .retrieve()
                .body(new ParameterizedTypeReference<>() {});

        return Objects.requireNonNull(drivers, "Location service returned an empty response body");
    }
}
