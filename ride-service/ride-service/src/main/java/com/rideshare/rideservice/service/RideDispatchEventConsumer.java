package com.rideshare.rideservice.service;

import com.rideshare.rideservice.event.RideDispatchEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

@Service
@Slf4j
@RequiredArgsConstructor
public class RideDispatchEventConsumer {

    private final RideService rideService;

    @KafkaListener(topics = "ride.dispatch", groupId = "ride-service-group")
    public void consume(RideDispatchEvent event) {
        log.info("Received dispatch for ride {} with {} nearby offers",
                event.rideId(),
                event.offers() == null ? 0 : event.offers().size());
        rideService.processDispatch(event);
    }
}
