package com.tomato.live.support.application;

import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.order.domain.CustomerOrder;
import com.tomato.live.order.domain.OrderStatusEvent;
import com.tomato.live.order.persistence.OrderRepository;
import com.tomato.live.order.persistence.OrderStatusEventRepository;
import com.tomato.live.payment.domain.Payment;
import com.tomato.live.payment.persistence.PaymentRepository;
import com.tomato.live.support.api.SupportEvent;
import com.tomato.live.support.api.SupportOrderData;
import com.tomato.live.tracking.api.TrackingUpdate;
import com.tomato.live.tracking.application.TrackingService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class SupportDataService {

    private final OrderRepository orderRepository;
    private final OrderStatusEventRepository statusEventRepository;
    private final PaymentRepository paymentRepository;
    private final TrackingService trackingService;

    public SupportDataService(OrderRepository orderRepository,
                              OrderStatusEventRepository statusEventRepository,
                              PaymentRepository paymentRepository,
                              TrackingService trackingService) {
        this.orderRepository = orderRepository;
        this.statusEventRepository = statusEventRepository;
        this.paymentRepository = paymentRepository;
        this.trackingService = trackingService;
    }

    @Transactional(readOnly = true)
    public SupportOrderData retrieve(UUID orderId, UUID requesterId, UserRole requesterRole) {
        CustomerOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order was not found"));
        if (requesterRole == UserRole.CUSTOMER && !order.getCustomerId().equals(requesterId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order was not found");
        }
        if (requesterRole != UserRole.CUSTOMER && requesterRole != UserRole.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Only the owning customer or an admin may ask support about this order");
        }

        TrackingUpdate tracking = trackingService.current(orderId, requesterId, requesterRole);
        Payment payment = paymentRepository.findByOrderId(orderId).orElse(null);
        List<SupportEvent> events = new ArrayList<>();
        for (OrderStatusEvent event : statusEventRepository.findByOrderIdOrderByOccurredAtAsc(orderId)) {
            events.add(new SupportEvent("ORDER_STATUS", event.getStatus().name(), event.getOccurredAt()));
        }
        if (payment != null) {
            events.add(new SupportEvent("PAYMENT", payment.getStatus().name(), payment.getCreatedAt()));
        }
        events.sort(java.util.Comparator.comparing(SupportEvent::occurredAt));

        return new SupportOrderData(order.getId(), order.getStatus(), order.getCreatedAt(),
                order.getRestaurantId(), order.getAssignedRiderId(), order.getTotal(),
                payment == null ? null : payment.getStatus(), payment == null ? null : payment.getCreatedAt(),
                tracking.riderLocation(), tracking.eta(), List.copyOf(events));
    }
}