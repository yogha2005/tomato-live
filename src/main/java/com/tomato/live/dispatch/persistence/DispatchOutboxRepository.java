package com.tomato.live.dispatch.persistence;

import com.tomato.live.dispatch.domain.DispatchOutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface DispatchOutboxRepository extends JpaRepository<DispatchOutboxEvent, UUID> {

    boolean existsByOrderId(UUID orderId);

    List<DispatchOutboxEvent> findTop50ByPublishedAtIsNullAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
            Instant now);
}