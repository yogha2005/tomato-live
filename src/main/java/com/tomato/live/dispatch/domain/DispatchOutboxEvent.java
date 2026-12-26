package com.tomato.live.dispatch.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "dispatch_outbox_events")
public class DispatchOutboxEvent {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false, unique = true)
    private UUID orderId;

    @Column(name = "event_type", nullable = false, length = 40)
    private String eventType;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "last_failure", length = 500)
    private String lastFailure;

    protected DispatchOutboxEvent() {
    }

    public DispatchOutboxEvent(UUID orderId, Instant now) {
        this.id = UUID.randomUUID();
        this.orderId = orderId;
        this.eventType = "ORDER_READY";
        this.nextAttemptAt = now;
    }

    public void markPublished(Instant now) {
        this.publishedAt = now;
        this.lastFailure = null;
    }

    public void recordFailure(Instant now, String failureMessage) {
        attemptCount++;
        long delaySeconds = Math.min(60, 1L << Math.min(attemptCount - 1, 6));
        nextAttemptAt = now.plusSeconds(delaySeconds);
        lastFailure = failureMessage == null ? "Message publishing failed"
                : failureMessage.substring(0, Math.min(failureMessage.length(), 500));
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public String getEventType() {
        return eventType;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }
}