package com.tomato.live.tracking.application;

import com.tomato.live.order.domain.CustomerOrder;
import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.order.persistence.OrderRepository;
import com.tomato.live.rider.persistence.RiderProfileRepository;
import com.tomato.live.tracking.api.TrackingEventType;
import com.tomato.live.tracking.api.TrackingUpdate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Clock;
import java.util.List;

@Component
public class TrackingEventListener {

    private final OrderRepository orderRepository;
    private final RiderProfileRepository riderProfileRepository;
    private final RiderLocationLookup riderLocationLookup;
    private final EtaCalculator etaCalculator;
    private final TrackingSubscriptionRegistry subscriptions;
    private final Clock clock;

    public TrackingEventListener(OrderRepository orderRepository,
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

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderChanged(TrackingChangedEvent event) {
        orderRepository.findById(event.orderId())
                .ifPresent(order -> subscriptions.publish(snapshot(order, event.eventType())));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onRiderLocationChanged(TrackingEventPublisher.RiderLocationChangedEvent event) {
        List<CustomerOrder> orders = orderRepository.findByAssignedRiderIdAndStatusIn(event.riderId(),
                List.of(OrderStatus.READY, OrderStatus.PICKED_UP));
        orders.forEach(order -> subscriptions.publish(snapshot(order, TrackingEventType.RIDER_LOCATION)));
    }

    private TrackingUpdate snapshot(CustomerOrder order, TrackingEventType eventType) {
        var riderId = order.getAssignedRiderId();
        var profile = riderId == null ? null : riderProfileRepository.findById(riderId).orElse(null);
        var location = profile == null ? java.util.Optional.<com.tomato.live.tracking.api.RiderLocationSnapshot>empty()
                : riderLocationLookup.findLatest(riderId, profile.getLastLocationUpdate());
        var eta = etaCalculator.estimate(location.orElse(null), order.getDeliveryLatitude(),
                order.getDeliveryLongitude(), clock.instant()).orElse(null);
        boolean terminal = order.getStatus() == OrderStatus.DELIVERED
                || order.getStatus() == OrderStatus.CANCELLED;
        return new TrackingUpdate(order.getId(), order.getStatus(), riderId,
                location.orElse(null), eta, eventType, clock.instant(), terminal);
    }
}