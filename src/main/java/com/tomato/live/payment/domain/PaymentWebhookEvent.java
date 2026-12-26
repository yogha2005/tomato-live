package com.tomato.live.payment.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_webhook_events")
public class PaymentWebhookEvent {

    @Id
    @Column(name = "event_id", length = 200)
    private String eventId;

    @Column(name = "event_type", nullable = false, length = 120)
    private String eventType;

    @Column(name = "payload_hash", nullable = false, length = 64)
    private String payloadHash;

    @Column(name = "order_id")
    private UUID orderId;

    @Column(precision = 12, scale = 2)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "processing_result", nullable = false, length = 20)
    private WebhookProcessingResult processingResult;

    @CreationTimestamp
    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    protected PaymentWebhookEvent() {
    }

    public PaymentWebhookEvent(String eventId, String eventType, String payloadHash,
                               UUID orderId, BigDecimal amount,
                               WebhookProcessingResult processingResult) {
        this.eventId = eventId;
        this.eventType = eventType;
        this.payloadHash = payloadHash;
        this.orderId = orderId;
        this.amount = amount;
        this.processingResult = processingResult;
    }

    public String getEventId() {
        return eventId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getPayloadHash() {
        return payloadHash;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public WebhookProcessingResult getProcessingResult() {
        return processingResult;
    }
}