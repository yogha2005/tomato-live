package com.tomato.live.support.api;

import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.payment.domain.PaymentStatus;
import com.tomato.live.tracking.api.EtaEstimate;
import com.tomato.live.tracking.api.RiderLocationSnapshot;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record SupportOrderData(
        UUID orderId,
        OrderStatus status,
        Instant createdAt,
        UUID restaurantId,
        UUID assignedRiderId,
        BigDecimal total,
        PaymentStatus paymentStatus,
        Instant paymentUpdatedAt,
        RiderLocationSnapshot riderLocation,
        EtaEstimate eta,
        List<SupportEvent> events) {
}