package com.tomato.live.payment.persistence;

import com.tomato.live.payment.domain.Payment;
import com.tomato.live.payment.domain.PaymentStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    boolean existsByOrderIdAndStatus(UUID orderId, PaymentStatus status);

    Optional<Payment> findByOrderId(UUID orderId);
}