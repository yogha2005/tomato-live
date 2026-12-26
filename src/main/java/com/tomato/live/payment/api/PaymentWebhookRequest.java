package com.tomato.live.payment.api;

import com.fasterxml.jackson.databind.JsonNode;

public record PaymentWebhookRequest(String id, String type, JsonNode data) {
}