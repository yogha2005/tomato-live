package com.tomato.live.support.application;

import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.support.api.DelayClassification;
import com.tomato.live.support.api.DelayReason;
import com.tomato.live.support.api.SupportEvent;
import com.tomato.live.support.api.SupportOrderData;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.Optional;

@Component
public class DelayClassifier {

    private final Duration paymentThreshold;
    private final Duration preparationThreshold;
    private final Duration assignmentThreshold;
    private final Duration pickupThreshold;
    private final Duration deliveryThreshold;
    private final Clock clock;

    public DelayClassifier(
            @Value("${app.support.delay-thresholds.payment:PT15M}") Duration paymentThreshold,
            @Value("${app.support.delay-thresholds.preparation:PT30M}") Duration preparationThreshold,
            @Value("${app.support.delay-thresholds.assignment:PT10M}") Duration assignmentThreshold,
            @Value("${app.support.delay-thresholds.pickup:PT10M}") Duration pickupThreshold,
            @Value("${app.support.delay-thresholds.delivery:PT45M}") Duration deliveryThreshold,
            Clock clock) {
        this.paymentThreshold = paymentThreshold;
        this.preparationThreshold = preparationThreshold;
        this.assignmentThreshold = assignmentThreshold;
        this.pickupThreshold = pickupThreshold;
        this.deliveryThreshold = deliveryThreshold;
        this.clock = clock;
    }

    public Optional<DelayClassification> classify(SupportOrderData order) {
        Instant now = clock.instant();
        if (order.status() == OrderStatus.PLACED && order.paymentStatus() == null) {
            return afterThreshold(DelayReason.PAYMENT_DELAY, order.createdAt(), paymentThreshold, now,
                    "No successful payment record exists and the order has remained PLACED");
        }
        if (order.status() == OrderStatus.ACCEPTED) {
            return afterThreshold(DelayReason.RESTAURANT_PREPARATION_DELAY,
                    statusTime(order, OrderStatus.ACCEPTED), preparationThreshold, now,
                    "The latest persisted order status is ACCEPTED; no later READY event is recorded");
        }
        if (order.status() == OrderStatus.READY && order.assignedRiderId() == null) {
            return afterThreshold(DelayReason.RIDER_ASSIGNMENT_DELAY,
                    statusTime(order, OrderStatus.READY), assignmentThreshold, now,
                    "The order is READY but has no assigned rider");
        }
        if (order.status() == OrderStatus.READY && order.assignedRiderId() != null) {
            return afterThreshold(DelayReason.RIDER_PICKUP_DELAY,
                    statusTime(order, OrderStatus.READY), pickupThreshold, now,
                    "The order is READY and assigned, but no PICKED_UP event is recorded");
        }
        if (order.status() == OrderStatus.PICKED_UP) {
            return afterThreshold(DelayReason.DELIVERY_DELAY,
                    statusTime(order, OrderStatus.PICKED_UP), deliveryThreshold, now,
                    "The latest persisted order status is PICKED_UP; no later DELIVERED event is recorded");
        }
        return Optional.empty();
    }

    private Instant statusTime(SupportOrderData order, OrderStatus status) {
        return order.events().stream()
                .filter(event -> event.status() != null && event.status().equals(status.name()))
                .max(Comparator.comparing(SupportEvent::occurredAt))
                .map(SupportEvent::occurredAt)
                .orElse(null);
    }

    private Optional<DelayClassification> afterThreshold(DelayReason reason, Instant since,
                                                         Duration threshold, Instant now, String evidence) {
        if (since == null || threshold.isNegative() || threshold.isZero()) {
            return Optional.empty();
        }
        long elapsed = Math.max(0, Duration.between(since, now).getSeconds());
        if (elapsed < threshold.getSeconds()) {
            return Optional.empty();
        }
        return Optional.of(new DelayClassification(reason, since, elapsed, threshold.getSeconds(), evidence));
    }
}