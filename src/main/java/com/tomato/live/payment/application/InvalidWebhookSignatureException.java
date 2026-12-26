package com.tomato.live.payment.application;

public class InvalidWebhookSignatureException extends RuntimeException {

    public InvalidWebhookSignatureException() {
        super("Webhook signature is invalid or expired");
    }
}