package com.rideshare.matchingservice.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class LocationClientConfig {

    @Bean
    public RestClient locationRestClient(@Value("${location.service.url}") String baseUrl)
    {
        return RestClient.builder().baseUrl(baseUrl).build();
    }
}
