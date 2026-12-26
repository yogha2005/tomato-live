package com.tomato.live.tracking.application;

import com.tomato.live.order.domain.CustomerOrder;
import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.order.persistence.OrderRepository;
import com.tomato.live.rider.persistence.RiderProfileRepository;
import com.tomato.live.tracking.api.TrackingEventType;
import com.tomato.live.tracking.api.TrackingUpdate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TrackingEventListenerTest {

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private RiderProfileRepository riderProfileRepository;
    @Mock
    private RiderLocationLookup riderLocationLookup;

    private TrackingSubscriptionRegistry registry;
    private TrackingEventListener listener;
    private RecordingEmitter emitter;

    @BeforeEach
    void setUp() {
        registry = new TrackingSubscriptionRegistry(() -> {
            emitter = new RecordingEmitter();
            return emitter;
        });
        listener = new TrackingEventListener(orderRepository, riderProfileRepository, riderLocationLookup,
                new EtaCalculator(5), registry, Clock.fixed(Instant.parse("2026-12-26T12:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void committedStatusChangePublishesStatusEvent() {
        CustomerOrder order = order(OrderStatus.READY);
        registry.subscribe(order.getId());
        when(orderRepository.findById(order.getId())).thenReturn(Optional.of(order));

        listener.onOrderChanged(new TrackingChangedEvent(order.getId(), TrackingEventType.STATUS));

        assertEquals(1, emitter.events.size());
        verify(orderRepository).findById(order.getId());
    }

    @Test
    void riderLocationChangePublishesOnlyForAssignedActiveDeliveries() {
        UUID riderId = UUID.randomUUID();
        CustomerOrder order = order(OrderStatus.PICKED_UP);
        order.assignRider(riderId);
        registry.subscribe(order.getId());
        when(orderRepository.findByAssignedRiderIdAndStatusIn(riderId,
                List.of(OrderStatus.READY, OrderStatus.PICKED_UP))).thenReturn(List.of(order));
        when(riderProfileRepository.findById(riderId)).thenReturn(Optional.empty());

        listener.onRiderLocationChanged(new TrackingEventPublisher.RiderLocationChangedEvent(riderId));

        assertEquals(1, emitter.events.size());
        verify(riderLocationLookup, org.mockito.Mockito.never()).findLatest(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any());
    }

    private CustomerOrder order(OrderStatus status) {
        CustomerOrder order = new CustomerOrder(UUID.randomUUID(), UUID.randomUUID(), new BigDecimal("30.00"));
        order.changeStatus(status);
        return order;
    }

    private static class RecordingEmitter extends SseEmitter {
        private final List<SseEventBuilder> events = new ArrayList<>();

        @Override
        public synchronized void send(SseEventBuilder builder) throws IOException {
            events.add(builder);
        }
    }
}