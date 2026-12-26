package com.tomato.live.tracking.application;

import com.tomato.live.tracking.api.TrackingEventType;

import java.util.UUID;

public record TrackingChangedEvent(UUID orderId, TrackingEventType eventType) {
}