package com.tomato.live.tracking.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record RiderLocationSnapshot(
        UUID riderId,
        BigDecimal lat,
        BigDecimal lng,
        Instant updatedAt) {
}