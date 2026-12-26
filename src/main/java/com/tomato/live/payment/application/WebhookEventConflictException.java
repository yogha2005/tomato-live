package com.tomato.live.payment.application;

public class WebhookEventConflictException extends RuntimeException {

    public WebhookEventConflictException() {
        super("Webhook event ID was already used with a different payload");
    }
}