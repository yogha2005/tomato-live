package com.tomato.live.rider.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RiderProfileTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");

    @Test
    void ridersWithoutRecentLocationAreOffline() {
        RiderProfile profile = new RiderProfile(UUID.randomUUID(), 2);
        assertFalse(profile.isOnline(NOW));

        profile.recordLocationUpdate(NOW.minusSeconds(59));
        assertTrue(profile.isOnline(NOW));

        profile.recordLocationUpdate(NOW.minusSeconds(60));
        assertFalse(profile.isOnline(NOW));
    }

    @Test
    void fullOrUnavailableRidersCannotBeDispatched() {
        RiderProfile profile = new RiderProfile(UUID.randomUUID(), 2);
        profile.recordLocationUpdate(NOW.minusSeconds(5));

        assertTrue(profile.isAvailableForDispatch(NOW, 1));
        assertFalse(profile.isAvailableForDispatch(NOW, 2));

        profile.setAcceptingOrders(false);
        assertFalse(profile.isAvailableForDispatch(NOW, 0));
    }

    @Test
    void capacityMustBePositive() {
        assertThrows(IllegalArgumentException.class, () -> new RiderProfile(UUID.randomUUID(), 0));
    }
}