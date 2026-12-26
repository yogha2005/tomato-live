package com.tomato.live.order.persistence;

import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.order.domain.OrderStatusEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderStatusEventRepository extends JpaRepository<OrderStatusEvent, UUID> {

    List<OrderStatusEvent> findByOrderIdOrderByOccurredAtAsc(UUID orderId);

    Optional<OrderStatusEvent> findFirstByOrderIdAndStatusOrderByOccurredAtDesc(UUID orderId, OrderStatus status);
}