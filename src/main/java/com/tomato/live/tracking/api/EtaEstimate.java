package com.tomato.live.tracking.api;

import java.time.Instant;

public record EtaEstimate(
        Instant estimatedDeliveryAt,
        double distanceMeters,
        double averageSpeedMetersPerSecond,
        String method) {
}