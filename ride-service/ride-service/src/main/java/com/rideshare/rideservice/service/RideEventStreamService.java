package com.rideshare.rideservice.service;

import com.rideshare.rideservice.dto.RideOfferResponse;
import com.rideshare.rideservice.dto.RideUpdateNotification;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
public class RideEventStreamService {

    private final ConcurrentHashMap<String, CopyOnWriteArrayList<SseEmitter>> emitters =
            new ConcurrentHashMap<>();

    public SseEmitter subscribe(String channel) {
        SseEmitter emitter = new SseEmitter(0L);
        CopyOnWriteArrayList<SseEmitter> channelEmitters =
                emitters.computeIfAbsent(channel, ignored -> new CopyOnWriteArrayList<>());
        channelEmitters.add(emitter);

        Runnable removeEmitter = () -> remove(channel, emitter);
        emitter.onCompletion(removeEmitter);
        emitter.onTimeout(removeEmitter);
        emitter.onError(error -> removeEmitter.run());
        return emitter;
    }

    public void sendOffer(String driverId, RideOfferResponse offer) {
        send("driver:" + driverId, "ride-offer", offer);
    }

    public void sendRideUpdate(
            String riderId,
            RideUpdateNotification notification
    ) {
        send("rider:" + riderId, "ride-update", notification);
    }

    public void sendOfferClosed(String driverId, String rideId) {
        send("driver:" + driverId, "offer-closed", rideId);
    }

    private void send(String channel, String eventName, Object data) {
        List<SseEmitter> channelEmitters = emitters.get(channel);
        if (channelEmitters == null) {
            return;
        }
        for (SseEmitter emitter : channelEmitters) {
            try {
                emitter.send(SseEmitter.event().name(eventName).data(data));
            } catch (IOException exception) {
                emitter.completeWithError(exception);
                remove(channel, emitter);
            }
        }
    }

    private void remove(String channel, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> channelEmitters = emitters.get(channel);
        if (channelEmitters != null) {
            channelEmitters.remove(emitter);
            if (channelEmitters.isEmpty()) {
                emitters.remove(channel, channelEmitters);
            }
        }
    }
}
