package com.tomato.live.dispatch.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "rider_offers")
public class RiderOffer {

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "rider_id", nullable = false)
    private UUID riderId;

    @Column(name = "attempt_number", nullable = false)
    private int attemptNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RiderOfferStatus status;

    @Column(name = "distance_meters", nullable = false, precision = 12, scale = 3)
    private BigDecimal distanceMeters;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "responded_at")
    private Instant respondedAt;

    protected RiderOffer() {
    }

    public RiderOffer(UUID orderId, UUID riderId, int attemptNumber,
                      double distanceMeters, Instant createdAt, Instant expiresAt) {
        this.id = UUID.randomUUID();
        this.orderId = orderId;
        this.riderId = riderId;
        this.attemptNumber = attemptNumber;
        this.distanceMeters = BigDecimal.valueOf(distanceMeters).setScale(3, java.math.RoundingMode.HALF_UP);
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.status = RiderOfferStatus.PENDING;
    }

    public void accept(Instant respondedAt) {
        this.status = RiderOfferStatus.ACCEPTED;
        this.respondedAt = respondedAt;
    }

    public void expire(Instant respondedAt) {
        this.status = RiderOfferStatus.EXPIRED;
        this.respondedAt = respondedAt;
    }

    public void cancel(Instant respondedAt) {
        this.status = RiderOfferStatus.CANCELLED;
        this.respondedAt = respondedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public UUID getRiderId() {
        return riderId;
    }

    public int getAttemptNumber() {
        return attemptNumber;
    }

    public RiderOfferStatus getStatus() {
        return status;
    }

    public BigDecimal getDistanceMeters() {
        return distanceMeters;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getRespondedAt() {
        return respondedAt;
    }
}