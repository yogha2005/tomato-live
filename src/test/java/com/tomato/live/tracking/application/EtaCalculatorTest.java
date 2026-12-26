package com.tomato.live.tracking.application;

import com.tomato.live.tracking.api.RiderLocationSnapshot;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EtaCalculatorTest {

    private final EtaCalculator calculator = new EtaCalculator(5.0);

    @Test
    void computesHaversineDistanceAndSpeedBasedEta() {
        Instant now = Instant.parse("2026-12-26T12:00:00Z");
        RiderLocationSnapshot rider = new RiderLocationSnapshot(UUID.randomUUID(),
                new BigDecimal("13.0827"), new BigDecimal("80.2707"), now);

        var eta = calculator.estimate(rider, new BigDecimal("13.0837"),
                new BigDecimal("80.2707"), now).orElseThrow();

        assertTrue(eta.distanceMeters() > 100 && eta.distanceMeters() < 120);
        assertEquals(eta.estimatedDeliveryAt(), now.plusSeconds(
                (long) Math.ceil(eta.distanceMeters() / 5.0)));
        assertEquals(5.0, eta.averageSpeedMetersPerSecond());
    }

    @Test
    void missingAnyCoordinateReturnsNoEstimate() {
        Instant now = Instant.parse("2026-12-26T12:00:00Z");
        assertTrue(calculator.estimate(null, BigDecimal.ONE, BigDecimal.ONE, now).isEmpty());
        assertTrue(calculator.estimate(new RiderLocationSnapshot(UUID.randomUUID(), BigDecimal.ONE,
                BigDecimal.ONE, now), null, BigDecimal.ONE, now).isEmpty());
    }
}