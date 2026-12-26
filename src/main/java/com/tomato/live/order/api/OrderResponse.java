package com.tomato.live.order.api;

import com.tomato.live.order.domain.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderResponse(
        UUID id,
        OrderStatus status,
        BigDecimal total,
        UUID restaurantId,
        Instant createdAt,
        List<OrderItemResponse> items) {
}