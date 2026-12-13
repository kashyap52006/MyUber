package com.rideshare.matchingservice.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaConfig {

    @Bean
    NewTopic rideDispatchTopic() {
        return TopicBuilder.name("ride.dispatch")
                .partitions(3)
                .replicas(1)
                .build();
    }
}
