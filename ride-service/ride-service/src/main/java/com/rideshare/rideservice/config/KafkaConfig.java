package com.rideshare.rideservice.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaConfig {

    //Topic where ride service published ride reqeust
    //Matching service subscribers to this topic

    @Bean
    public NewTopic rideReqeustedTopic(){
        return TopicBuilder.name("ride.requested")
                .partitions(3)
                .replicas(1)
                .build();
    }
    // Matching service publishes the complete set of nearby driver offers.

    @Bean
    public NewTopic rideDispatchTopic() {
        return TopicBuilder.name("ride.dispatch")
                .partitions(3)
                .replicas(1)
                .build();
    }

}
