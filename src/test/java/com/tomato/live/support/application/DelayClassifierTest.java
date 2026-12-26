package com.tomato.live.support.application;

import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.support.api.DelayReason;
import com.tomato.live.support.api.SupportEvent;
import com.tomato.live.support.api.SupportOrderData;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DelayClassifierTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");
    private final DelayClassifier classifier = new DelayClassifier(
            Duration.ofMinutes(15), Duration.ofMinutes(30), Duration.ofMinutes(10),
            Duration.ofMinutes(10), Duration.ofMinutes(45), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void classifiesRestaurantPreparationOnlyAfterItsThresholdWithStatusEventEvidence() {
        Instant acceptedAt = NOW.minus(Duration.ofMinutes(35));
        SupportOrderData order = order(OrderStatus.ACCEPTED,
                List.of(new SupportEvent("ORDER_STATUS", "ACCEPTED", acceptedAt)), null, null);

        var result = classifier.classify(order).orElseThrow();

        assertEquals(DelayReason.RESTAURANT_PREPARATION_DELAY, result.reason());
        assertEquals(acceptedAt, result.observedSince());
        assertTrue(result.evidence().contains("ACCEPTED"));
    }

    @Test
    void doesNotClassifyDelayBeforeConfiguredThresholdOrWithoutSupportingTimestamp() {
        assertTrue(classifier.classify(order(OrderStatus.ACCEPTED,
                List.of(new SupportEvent("ORDER_STATUS", "ACCEPTED", NOW.minusSeconds(60))), null, null)).isEmpty());
        assertTrue(classifier.classify(order(OrderStatus.READY, List.of(), null, null)).isEmpty());
    }

    @Test
    void distinguishesAssignmentPickupDeliveryAndPaymentEvidence() {
        assertEquals(DelayReason.RIDER_ASSIGNMENT_DELAY, classifier.classify(order(OrderStatus.READY,
                List.of(new SupportEvent("ORDER_STATUS", "READY", NOW.minus(Duration.ofMinutes(20)))),
                null, null)).orElseThrow().reason());
        assertEquals(DelayReason.RIDER_PICKUP_DELAY, classifier.classify(order(OrderStatus.READY,
                List.of(new SupportEvent("ORDER_STATUS", "READY", NOW.minus(Duration.ofMinutes(20)))),
                UUID.randomUUID(), null)).orElseThrow().reason());
        assertEquals(DelayReason.DELIVERY_DELAY, classifier.classify(order(OrderStatus.PICKED_UP,
                List.of(new SupportEvent("ORDER_STATUS", "PICKED_UP", NOW.minus(Duration.ofMinutes(50)))),
                UUID.randomUUID(), null)).orElseThrow().reason());
        assertEquals(DelayReason.PAYMENT_DELAY, classifier.classify(order(OrderStatus.PLACED,
                List.of(), null, NOW.minus(Duration.ofMinutes(20)))).orElseThrow().reason());
    }

    private SupportOrderData order(OrderStatus status, List<SupportEvent> events,
                                   UUID riderId, Instant createdAt) {
        return new SupportOrderData(UUID.randomUUID(), status,
                createdAt == null ? NOW.minusSeconds(10) : createdAt,
                UUID.randomUUID(), riderId, new BigDecimal("20.00"), null, null,
                null, null, events);
    }
}