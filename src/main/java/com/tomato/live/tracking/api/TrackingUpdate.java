package com.tomato.live.tracking.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.tomato.live.order.domain.OrderStatus;

import java.time.Instant;
import java.util.UUID;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record TrackingUpdate(
        UUID orderId,
        OrderStatus status,
        UUID assignedRiderId,
        RiderLocationSnapshot riderLocation,
        EtaEstimate eta,
        TrackingEventType eventType,
        Instant emittedAt,
        boolean terminal) {
}