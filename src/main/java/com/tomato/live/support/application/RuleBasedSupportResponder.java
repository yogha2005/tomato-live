package com.tomato.live.support.application;

import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.support.api.DelayClassification;
import com.tomato.live.support.api.SupportOrderData;
import org.springframework.stereotype.Component;

import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

@Component
public class RuleBasedSupportResponder {

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ISO_OFFSET_DATE_TIME
            .withZone(ZoneOffset.UTC);

    public String answer(String question, SupportOrderData order, DelayClassification delay) {
        String normalized = question.toLowerCase(Locale.ROOT);
        if (normalized.contains("payment") || normalized.contains("paid")) {
            return order.paymentStatus() == null
                    ? "No successful payment is recorded for this order."
                    : "Payment status is " + order.paymentStatus() + " (recorded at "
                    + format(order.paymentUpdatedAt()) + ").";
        }
        if (normalized.contains("pick up") || normalized.contains("picked") || normalized.contains("pickup")) {
            if (order.status() == OrderStatus.PICKED_UP || order.status() == OrderStatus.DELIVERED) {
                return "The order has been picked up. Current status: " + order.status() + ".";
            }
            return order.status() == OrderStatus.READY && order.assignedRiderId() != null
                    ? "The order is READY and a rider is assigned, but no PICKED_UP event is recorded."
                    : "The order is currently " + order.status() + "; a pickup is not recorded.";
        }
        if (normalized.contains("late") || normalized.contains("delay") || normalized.contains("why")) {
            if (delay != null) {
                return "The system classifies a possible " + delay.reason() + " based on persisted data: "
                        + delay.evidence() + ". Elapsed time is " + delay.elapsedSeconds()
                        + " seconds (threshold " + delay.thresholdSeconds() + " seconds).";
            }
            return "The stored order data does not currently meet a configured delay threshold, so no delay cause is supported.";
        }
        if (normalized.contains("when") || normalized.contains("expect") || normalized.contains("eta")) {
            return order.eta() == null
                    ? "An ETA is unavailable because the latest rider location or delivery coordinates are missing."
                    : "The distance-based estimated delivery time is "
                    + format(order.eta().estimatedDeliveryAt()) + " UTC.";
        }
        if (normalized.contains("where") || normalized.contains("location") || normalized.contains("rider")) {
            if (order.assignedRiderId() == null) {
                return "No rider is currently assigned to this order.";
            }
            return order.riderLocation() == null
                    ? "Rider " + order.assignedRiderId() + " is assigned, but no latest location is available."
                    : "Rider " + order.assignedRiderId() + " last reported coordinates "
                    + order.riderLocation().lat() + ", " + order.riderLocation().lng()
                    + " at " + format(order.riderLocation().updatedAt()) + " UTC.";
        }
        return "Order status is " + order.status() + ". Created at " + format(order.createdAt())
                + ". Restaurant ID: " + order.restaurantId() + ".";
    }

    private String format(java.time.Instant instant) {
        return instant == null ? "not available" : TIME_FORMAT.format(instant);
    }
}