package com.tomato.live.tracking.application;

import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.order.domain.CustomerOrder;
import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.order.persistence.OrderRepository;
import com.tomato.live.rider.domain.RiderProfile;
import com.tomato.live.rider.persistence.RiderProfileRepository;
import com.tomato.live.tracking.api.TrackingEventType;
import com.tomato.live.tracking.api.RiderLocationSnapshot;
import com.tomato.live.tracking.api.TrackingUpdate;
import com.tomato.live.tracking.domain.OrderTrackingAccessDeniedException;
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
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TrackingServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");

    @Mock
    private OrderRepository orderRepository;
    @Mock
    private RiderProfileRepository riderProfileRepository;
    @Mock
    private RiderLocationLookup locationLookup;

    private TrackingService service;
    private CustomerOrder order;
    private UUID orderId;
    private UUID customerId;
    private UUID otherCustomerId;
    private TrackingSubscriptionRegistry registry;

    @BeforeEach
    void setUp() {
        customerId = UUID.randomUUID();
        otherCustomerId = UUID.randomUUID();
        order = new CustomerOrder(customerId, UUID.randomUUID(), new BigDecimal("30.00"),
                new BigDecimal("13.1000"), new BigDecimal("80.3000"));
        orderId = order.getId();
        order.changeStatus(OrderStatus.READY);
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(order));
        registry = new TrackingSubscriptionRegistry(() -> {
            return new RecordingEmitter();
        });
        service = new TrackingService(orderRepository, riderProfileRepository, locationLookup,
                new EtaCalculator(5), registry, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void ownerCustomerGetsInitialSnapshotAndStreamRemainsOpen() {
        SseEmitter subscribed = service.subscribe(orderId, customerId, UserRole.CUSTOMER);

        assertTrue(subscribed instanceof RecordingEmitter);
        assertEquals(1, registry.subscriberCount(orderId));
        assertEquals(1, ((RecordingEmitter) subscribed).events.size());
        assertFalse(((RecordingEmitter) subscribed).completed);
    }

    @Test
    void otherCustomerAndUnassignedRiderAreDenied() {
        assertThrows(OrderTrackingAccessDeniedException.class,
                () -> service.current(orderId, otherCustomerId, UserRole.CUSTOMER));
        assertThrows(OrderTrackingAccessDeniedException.class,
                () -> service.current(orderId, UUID.randomUUID(), UserRole.RIDER));
    }

    @Test
    void adminCanReadSnapshotAndMissingRiderLocationProducesNoEta() {
        TrackingUpdate snapshot = service.current(orderId, UUID.randomUUID(), UserRole.ADMIN);

        assertEquals(OrderStatus.READY, snapshot.status());
        assertNull(snapshot.assignedRiderId());
        assertNull(snapshot.riderLocation());
        assertNull(snapshot.eta());
        assertFalse(snapshot.terminal());
    }

        @Test
        void assignedRiderCanTrackAndSnapshotIncludesLatestLocationAndEta() {
        UUID riderId = UUID.randomUUID();
        order.assignRider(riderId);
        RiderProfile profile = new RiderProfile(riderId, 2);
        profile.recordLocationUpdate(NOW.minusSeconds(3));
        when(riderProfileRepository.findById(riderId)).thenReturn(Optional.of(profile));
        when(locationLookup.findLatest(riderId, profile.getLastLocationUpdate())).thenReturn(Optional.of(
            new RiderLocationSnapshot(riderId, new BigDecimal("13.0827"),
                new BigDecimal("80.2707"), profile.getLastLocationUpdate())));

        TrackingUpdate snapshot = service.current(orderId, riderId, UserRole.RIDER);

        assertEquals(riderId, snapshot.assignedRiderId());
        assertEquals(new BigDecimal("13.0827"), snapshot.riderLocation().lat());
        assertTrue(snapshot.eta().distanceMeters() > 0);
        assertThrows(OrderTrackingAccessDeniedException.class,
            () -> service.current(orderId, UUID.randomUUID(), UserRole.RIDER));
        }

    @Test
    void terminalInitialSnapshotCompletesStream() {
        order.changeStatus(OrderStatus.DELIVERED);

        RecordingEmitter terminalEmitter = (RecordingEmitter) service.subscribe(
                orderId, customerId, UserRole.CUSTOMER);

        assertTrue(terminalEmitter.completed);
        assertEquals(0, registry.subscriberCount(orderId));
    }

    @Test
    void terminalUpdateCompletesAnExistingSubscription() {
        RecordingEmitter terminalEmitter = (RecordingEmitter) registry.subscribe(orderId);
        order.changeStatus(OrderStatus.CANCELLED);
        registry.publish(service.current(orderId, customerId, UserRole.CUSTOMER));

        assertTrue(terminalEmitter.completed);
        assertEquals(0, registry.subscriberCount(orderId));
    }

    private static class RecordingEmitter extends SseEmitter {
        private final ArrayList<SseEventBuilder> events = new ArrayList<>();
        private boolean completed;

        @Override
        public synchronized void send(SseEventBuilder builder) throws IOException {
            events.add(builder);
        }

        @Override
        public synchronized void complete() {
            completed = true;
        }
    }
}