package com.tomato.live.order.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
public class OrderIdempotencyKeyId implements Serializable {

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String key;

    protected OrderIdempotencyKeyId() {
    }

    public OrderIdempotencyKeyId(UUID customerId, String key) {
        this.customerId = customerId;
        this.key = key;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof OrderIdempotencyKeyId that)) {
            return false;
        }
        return Objects.equals(customerId, that.customerId) && Objects.equals(key, that.key);
    }

    @Override
    public int hashCode() {
        return Objects.hash(customerId, key);
    }
}