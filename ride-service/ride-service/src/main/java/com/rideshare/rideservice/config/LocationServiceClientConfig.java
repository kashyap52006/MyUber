package com.rideshare.rideservice.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class LocationServiceClientConfig {

    @Bean
    RestClient locationServiceRestClient(@Value("${location.service.url}") String baseUrl) {
        return RestClient.builder().baseUrl(baseUrl).build();
    }
}
