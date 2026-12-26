package com.tomato.live.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "order_idempotency_keys")
public class OrderIdempotencyKey {

    @EmbeddedId
    private OrderIdempotencyKeyId id;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private CustomerOrder order;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected OrderIdempotencyKey() {
    }

    public OrderIdempotencyKey(UUID customerId, String key, String requestHash, CustomerOrder order) {
        this.id = new OrderIdempotencyKeyId(customerId, key);
        this.requestHash = requestHash;
        this.order = order;
    }

    public String getRequestHash() {
        return requestHash;
    }

    public CustomerOrder getOrder() {
        return order;
    }
}