package com.tomato.live.dispatch.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "dispatch_jobs")
public class DispatchJob {

    @Id
    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private DispatchJobStatus status;

    @Column(name = "active_offer_id", unique = true)
    private UUID activeOfferId;

    @Column(name = "last_error", length = 255)
    private String lastError;

    @Version
    @Column(nullable = false)
    private long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected DispatchJob() {
    }

    public DispatchJob(UUID orderId) {
        this.orderId = orderId;
        this.status = DispatchJobStatus.QUEUED;
    }

    public void beginSearch() {
        this.status = DispatchJobStatus.SEARCHING;
        this.lastError = null;
    }

    public void offerCreated(UUID offerId) {
        this.activeOfferId = offerId;
        this.status = DispatchJobStatus.OFFERED;
        this.lastError = null;
    }

    public void offerExpired() {
        this.activeOfferId = null;
        this.status = DispatchJobStatus.SEARCHING;
    }

    public void assigned() {
        this.activeOfferId = null;
        this.status = DispatchJobStatus.ASSIGNED;
        this.lastError = null;
    }

    public void exhaust(String reason) {
        this.activeOfferId = null;
        this.status = DispatchJobStatus.EXHAUSTED;
        this.lastError = reason;
    }

    public void cancel() {
        this.activeOfferId = null;
        this.status = DispatchJobStatus.CANCELLED;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public DispatchJobStatus getStatus() {
        return status;
    }

    public UUID getActiveOfferId() {
        return activeOfferId;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
