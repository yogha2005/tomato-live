package com.tomato.live.order.persistence;

import com.tomato.live.order.domain.OrderIdempotencyKey;
import com.tomato.live.order.domain.OrderIdempotencyKeyId;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderIdempotencyKeyRepository
        extends JpaRepository<OrderIdempotencyKey, OrderIdempotencyKeyId> {
}