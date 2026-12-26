package com.tomato.live.tracking.application;

import com.tomato.live.tracking.api.TrackingEventType;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class TrackingEventPublisher {

    private final ApplicationEventPublisher publisher;

    public TrackingEventPublisher(ApplicationEventPublisher publisher) {
        this.publisher = publisher;
    }

    public void orderChanged(UUID orderId, TrackingEventType eventType) {
        publisher.publishEvent(new TrackingChangedEvent(orderId, eventType));
    }

    public void riderLocationChanged(UUID riderId) {
        publisher.publishEvent(new RiderLocationChangedEvent(riderId));
    }

    public record RiderLocationChangedEvent(UUID riderId) {
    }
}