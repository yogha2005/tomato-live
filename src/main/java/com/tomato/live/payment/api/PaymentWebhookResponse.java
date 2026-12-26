package com.tomato.live.payment.api;

import com.tomato.live.payment.domain.WebhookProcessingResult;

public record PaymentWebhookResponse(
        String eventId,
        WebhookProcessingResult result,
        boolean duplicate) {
}