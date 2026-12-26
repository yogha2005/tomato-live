package com.tomato.live.rider.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RiderLocationResponse(
        UUID riderId,
        BigDecimal lat,
        BigDecimal lng,
        Instant lastLocationUpdate,
        boolean online) {
}