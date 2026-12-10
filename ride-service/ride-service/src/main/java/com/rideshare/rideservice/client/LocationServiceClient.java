package com.rideshare.rideservice.client;

import com.rideshare.rideservice.dto.DriverLocationUpdateRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class LocationServiceClient {

    private final RestClient restClient;

    public LocationServiceClient(RestClient locationServiceRestClient) {
        this.restClient = locationServiceRestClient;
    }

    public void setOnline(String driverId) {
        restClient.put()
                .uri("/api/v1/locations/drivers/{driverId}/online", driverId)
                .retrieve()
                .toBodilessEntity();
    }

    public void updateLocation(String driverId, DriverLocationUpdateRequest request) {
        restClient.post()
                .uri("/api/v1/locations/drivers/{driverId}/location", driverId)
                .body(request)
                .retrieve()
                .toBodilessEntity();
    }

    public void setOffline(String driverId) {
        restClient.delete()
                .uri("/api/v1/locations/drivers/{driverId}", driverId)
                .retrieve()
                .toBodilessEntity();
    }
}
