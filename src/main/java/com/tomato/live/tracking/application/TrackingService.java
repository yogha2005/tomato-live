package com.tomato.live.tracking.application;

import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.order.domain.CustomerOrder;
import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.order.persistence.OrderRepository;
import com.tomato.live.rider.persistence.RiderProfileRepository;
import com.tomato.live.tracking.api.TrackingEventType;
import com.tomato.live.tracking.api.TrackingUpdate;
import com.tomato.live.tracking.domain.OrderTrackingAccessDeniedException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Clock;
import java.util.UUID;

@Service
public class TrackingService {

    private final OrderRepository orderRepository;
    private final RiderProfileRepository riderProfileRepository;
    private final RiderLocationLookup riderLocationLookup;
    private final EtaCalculator etaCalculator;
    private final TrackingSubscriptionRegistry subscriptions;
    private final Clock clock;

    public TrackingService(OrderRepository orderRepository,
                           RiderProfileRepository riderProfileRepository,
                           RiderLocationLookup riderLocationLookup,
                           EtaCalculator etaCalculator,
                           TrackingSubscriptionRegistry subscriptions,
                           Clock clock) {
        this.orderRepository = orderRepository;
        this.riderProfileRepository = riderProfileRepository;
        this.riderLocationLookup = riderLocationLookup;
        this.etaCalculator = etaCalculator;
        this.subscriptions = subscriptions;
        this.clock = clock;
    }

    @Transactional
    public SseEmitter subscribe(UUID orderId, UUID requesterId, UserRole requesterRole) {
        CustomerOrder order = loadAndAuthorize(orderId, requesterId, requesterRole);
        SseEmitter emitter = subscriptions.subscribe(orderId);
        TrackingUpdate initial = snapshot(order, TrackingEventType.TRACKING);
        try {
            emitter.send(SseEmitter.event().name("tracking").data(initial));
            if (initial.terminal()) {
                subscriptions.complete(orderId, emitter);
            }
        } catch (java.io.IOException exception) {
            emitter.completeWithError(exception);
        }
        return emitter;
    }

    @Transactional(readOnly = true)
    public TrackingUpdate current(UUID orderId, UUID requesterId, UserRole requesterRole) {
        return snapshot(loadAndAuthorize(orderId, requesterId, requesterRole), TrackingEventType.TRACKING);
    }

    private CustomerOrder loadAndAuthorize(UUID orderId, UUID requesterId, UserRole requesterRole) {
        CustomerOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order was not found"));
        boolean customerOwner = requesterRole == UserRole.CUSTOMER
                && order.getCustomerId().equals(requesterId);
        boolean assignedRider = requesterRole == UserRole.RIDER
                && requesterId.equals(order.getAssignedRiderId());
        boolean admin = requesterRole == UserRole.ADMIN;
        if (!customerOwner && !assignedRider && !admin) {
            throw new OrderTrackingAccessDeniedException();
        }
        return order;
    }

    private TrackingUpdate snapshot(CustomerOrder order, TrackingEventType eventType) {
        UUID riderId = order.getAssignedRiderId();
        var profile = riderId == null ? null : riderProfileRepository.findById(riderId).orElse(null);
        var location = profile == null ? java.util.Optional.<com.tomato.live.tracking.api.RiderLocationSnapshot>empty()
                : riderLocationLookup.findLatest(riderId, profile.getLastLocationUpdate());
        var eta = etaCalculator.estimate(location.orElse(null), order.getDeliveryLatitude(),
                order.getDeliveryLongitude(), clock.instant()).orElse(null);
        boolean terminal = order.getStatus() == OrderStatus.DELIVERED
                || order.getStatus() == OrderStatus.CANCELLED;
        return new TrackingUpdate(order.getId(), order.getStatus(), riderId, location.orElse(null),
                eta, eventType, clock.instant(), terminal);
    }
}