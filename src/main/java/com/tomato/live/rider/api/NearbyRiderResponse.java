package com.tomato.live.rider.api;

import java.time.Instant;
import java.util.UUID;

public record NearbyRiderResponse(
        UUID riderId,
        double lat,
        double lng,
        double distanceMeters,
        Instant lastLocationUpdate,
        int capacity) {
}