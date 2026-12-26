package com.tomato.live.payment.api;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

public record PaymentWebhookData(
        @JsonProperty("order_id") String orderId,
        BigDecimal amount) {
}