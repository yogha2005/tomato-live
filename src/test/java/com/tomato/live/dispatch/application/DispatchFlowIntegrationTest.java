package com.tomato.live.dispatch.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.dispatch.domain.DispatchJob;
import com.tomato.live.dispatch.domain.DispatchJobStatus;
import com.tomato.live.dispatch.domain.RiderOffer;
import com.tomato.live.dispatch.domain.RiderOfferStatus;
import com.tomato.live.dispatch.messaging.OrderReadyEvent;
import com.tomato.live.dispatch.persistence.DispatchJobRepository;
import com.tomato.live.dispatch.persistence.RiderOfferRepository;
import com.tomato.live.identity.application.AuthenticatedUser;
import com.tomato.live.identity.application.JwtService;
import com.tomato.live.identity.domain.AppUser;
import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.identity.persistence.UserRepository;
import com.tomato.live.order.domain.CustomerOrder;
import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.order.persistence.OrderRepository;
import com.tomato.live.rider.api.NearbyRiderResponse;
import com.tomato.live.rider.application.RiderAvailabilityService;
import com.tomato.live.rider.domain.RiderProfile;
import com.tomato.live.rider.persistence.RiderProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DispatchFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private RiderProfileRepository riderProfileRepository;
    @Autowired
    private DispatchJobRepository dispatchJobRepository;
    @Autowired
    private RiderOfferRepository riderOfferRepository;
    @Autowired
    private DispatchOrderLifecycleService lifecycleService;
    @Autowired
    private DispatchOrchestrator dispatchOrchestrator;
    @Autowired
    private RiderOfferService riderOfferService;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private Clock clock;
    @MockBean
    private RiderAvailabilityService riderAvailabilityService;

    private AppUser customer;
    private AppUser restaurant;
    private AppUser riderOne;
    private AppUser riderTwo;
    private String riderOneToken;
    private String riderTwoToken;

    @BeforeEach
    void setUp() {
        customer = createUser(UserRole.CUSTOMER);
        restaurant = createUser(UserRole.RESTAURANT);
        riderOne = createRider(1);
        riderTwo = createRider(2);
        riderOneToken = jwt(riderOne);
        riderTwoToken = jwt(riderTwo);
    }

    @Test
    void readyEventCreatesNearestRiderOfferAndDuplicateMessageDoesNotCreateAnother() {
        CustomerOrder order = readyOrder();
        when(riderAvailabilityService.findAllNearbyAvailableRiders(13.0827, 80.2707, 5_000))
                .thenReturn(nearby(riderOne, riderTwo));
        OrderReadyEvent event = new OrderReadyEvent(UUID.randomUUID(), order.getId());

        dispatchOrchestrator.onOrderReady(event);
        dispatchOrchestrator.onOrderReady(event);

        List<RiderOffer> offers = riderOfferRepository.findByOrderIdOrderByAttemptNumberAsc(order.getId());
        assertEquals(1, offers.size());
        assertEquals(riderOne.getId(), offers.get(0).getRiderId());
        assertEquals(RiderOfferStatus.PENDING, offers.get(0).getStatus());
        assertEquals(DispatchJobStatus.OFFERED,
                dispatchJobRepository.findById(order.getId()).orElseThrow().getStatus());
    }

    @Test
    void exhaustedSearchCanRetryWhenCapacityBecomesAvailable() {
        CustomerOrder order = readyOrder();
        when(riderAvailabilityService.findAllNearbyAvailableRiders(anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(List.of(), nearby(riderOne));
        dispatchOrchestrator.onOrderReady(new OrderReadyEvent(UUID.randomUUID(), order.getId()));
        assertEquals(DispatchJobStatus.EXHAUSTED, dispatchJobRepository.findById(order.getId()).orElseThrow().getStatus());
        assertTrue(lifecycleService.retryExhausted(order.getId(),
                "No nearby online rider with remaining capacity", Instant.now().plusSeconds(60)));
        dispatchOrchestrator.dispatchNext(order.getId());
        assertEquals(DispatchJobStatus.OFFERED, dispatchJobRepository.findById(order.getId()).orElseThrow().getStatus());
    }

    @Test
    void riderCanListOwnOffersAndAcceptTheIntendedOffer() throws Exception {
        CustomerOrder order = readyOrder();
        when(riderAvailabilityService.findAllNearbyAvailableRiders(anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(nearby(riderOne, riderTwo));
        dispatchOrchestrator.onOrderReady(new OrderReadyEvent(UUID.randomUUID(), order.getId()));
        RiderOffer offer = riderOfferRepository.findFirstByOrderIdAndStatus(order.getId(), RiderOfferStatus.PENDING)
                .orElseThrow();

        mockMvc.perform(get("/api/riders/{id}/offers", riderOne.getId())
                        .header("Authorization", "Bearer " + riderOneToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offers[0].offer_id").value(offer.getId().toString()))
                .andExpect(jsonPath("$.offers[0].order_id").value(order.getId().toString()));

        mockMvc.perform(get("/api/riders/{id}/offers", riderOne.getId())
                        .header("Authorization", "Bearer " + riderTwoToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/riders/{id}/offers/{offerId}/accept", riderOne.getId(), offer.getId())
                        .header("Authorization", "Bearer " + riderOneToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offer_id").value(offer.getId().toString()))
                .andExpect(jsonPath("$.assigned_rider_id").value(riderOne.getId().toString()))
                .andExpect(jsonPath("$.status").value("READY"));

        assertEquals(riderOne.getId(), orderRepository.findById(order.getId()).orElseThrow().getAssignedRiderId());
        assertEquals(RiderOfferStatus.ACCEPTED, riderOfferRepository.findById(offer.getId()).orElseThrow().getStatus());
        assertEquals(DispatchJobStatus.ASSIGNED,
                dispatchJobRepository.findById(order.getId()).orElseThrow().getStatus());
    }

    @Test
    void riderCannotAcceptAnotherRidersOffer() {
        CustomerOrder order = readyOrder();
        when(riderAvailabilityService.findAllNearbyAvailableRiders(anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(nearby(riderOne, riderTwo));
        dispatchOrchestrator.onOrderReady(new OrderReadyEvent(UUID.randomUUID(), order.getId()));
        RiderOffer offer = riderOfferRepository.findFirstByOrderIdAndStatus(order.getId(), RiderOfferStatus.PENDING)
                .orElseThrow();

        assertThrows(ResponseStatusException.class,
                () -> riderOfferService.acceptOffer(offer.getId(), riderTwo.getId(), UserRole.RIDER));
        assertNull(orderRepository.findById(order.getId()).orElseThrow().getAssignedRiderId());
    }

    @Test
    void offerExpiresAtThirtySecondsAndDispatchMovesToTheNextNearestRider() {
        CustomerOrder order = readyOrder();
        when(riderAvailabilityService.findAllNearbyAvailableRiders(anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(nearby(riderOne, riderTwo));
        dispatchOrchestrator.onOrderReady(new OrderReadyEvent(UUID.randomUUID(), order.getId()));
        RiderOffer firstOffer = riderOfferRepository.findFirstByOrderIdAndStatus(
                order.getId(), RiderOfferStatus.PENDING).orElseThrow();

        assertEquals(RiderOfferService.OFFER_LIFETIME,
                java.time.Duration.between(firstOffer.getCreatedAt(), firstOffer.getExpiresAt()));
        assertFalse(riderOfferService.expireOfferIfDue(firstOffer.getId(), firstOffer.getExpiresAt().minusNanos(1)));
        assertTrue(riderOfferService.expireOfferIfDue(firstOffer.getId(), firstOffer.getExpiresAt()));
        dispatchOrchestrator.dispatchNext(order.getId());

        List<RiderOffer> offers = riderOfferRepository.findByOrderIdOrderByAttemptNumberAsc(order.getId());
        assertEquals(2, offers.size());
        assertEquals(RiderOfferStatus.EXPIRED, offers.get(0).getStatus());
        assertEquals(riderTwo.getId(), offers.get(1).getRiderId());
        assertEquals(RiderOfferStatus.PENDING, offers.get(1).getStatus());
    }

    @Test
    void simultaneousRiderAcceptancesCanAssignAnOrderOnlyOnce() throws Exception {
        CustomerOrder order = readyOrder();
        when(riderAvailabilityService.findAllNearbyAvailableRiders(anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(nearby(riderOne, riderTwo));
        dispatchOrchestrator.onOrderReady(new OrderReadyEvent(UUID.randomUUID(), order.getId()));
        RiderOffer offerOne = riderOfferRepository.findFirstByOrderIdAndStatus(order.getId(), RiderOfferStatus.PENDING)
                .orElseThrow();
        RiderOffer offerTwo = riderOfferRepository.saveAndFlush(new RiderOffer(order.getId(), riderTwo.getId(),
                2, 200, clock.instant(), clock.instant().plus(RiderOfferService.OFFER_LIFETIME)));

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> first = executor.submit(() -> acceptAfter(start, offerOne.getId(), riderOne.getId()));
            Future<Boolean> second = executor.submit(() -> acceptAfter(start, offerTwo.getId(), riderTwo.getId()));
            start.countDown();
            int successfulAcceptances = (first.get() ? 1 : 0) + (second.get() ? 1 : 0);
            assertEquals(1, successfulAcceptances);
        } finally {
            executor.shutdownNow();
        }

        CustomerOrder storedOrder = orderRepository.findById(order.getId()).orElseThrow();
        assertTrue(storedOrder.getAssignedRiderId().equals(riderOne.getId())
                || storedOrder.getAssignedRiderId().equals(riderTwo.getId()));
        assertEquals(1, riderOfferRepository.findByOrderIdAndStatus(order.getId(), RiderOfferStatus.ACCEPTED).size());
    }

    @Test
    void concurrentOrdersCannotReserveMorePendingOffersThanRiderCapacity() throws Exception {
        AppUser capacityOneRider = createRider(1);
        CustomerOrder orderOne = readyOrder();
        CustomerOrder orderTwo = readyOrder();
        lifecycleService.beginSearch(orderOne.getId());
        lifecycleService.beginSearch(orderTwo.getId());

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<OfferCreationResult> first = executor.submit(() -> createOfferAfter(
                    start, orderOne.getId(), capacityOneRider.getId()));
            Future<OfferCreationResult> second = executor.submit(() -> createOfferAfter(
                    start, orderTwo.getId(), capacityOneRider.getId()));
            start.countDown();
            List<OfferCreationResult> results = List.of(first.get(), second.get());
            assertEquals(1, results.stream().filter(result -> result == OfferCreationResult.CREATED).count());
            assertEquals(1, results.stream().filter(result -> result == OfferCreationResult.NOT_ELIGIBLE).count());
        } finally {
            executor.shutdownNow();
        }

        assertEquals(1, riderOfferRepository.countByRiderIdAndStatusAndExpiresAtAfter(
                capacityOneRider.getId(), RiderOfferStatus.PENDING, clock.instant()));
    }

    @Test
    void databaseAvailabilityQueryExcludesRiderWhosePendingOfferConsumesCapacity() {
        CustomerOrder order = readyOrder();
        lifecycleService.beginSearch(order.getId());
        assertEquals(OfferCreationResult.CREATED,
                riderOfferService.createOffer(order.getId(), riderOne.getId(), 100));

        var eligible = riderProfileRepository.findAvailableForDispatch(
                List.of(riderOne.getId()), clock.instant().minusSeconds(60), clock.instant(),
                List.of(OrderStatus.ACCEPTED, OrderStatus.READY, OrderStatus.PICKED_UP),
                RiderOfferStatus.PENDING);

        assertTrue(eligible.stream().noneMatch(profile -> profile.getRiderId().equals(riderOne.getId())));
    }

    @Test
    void noCoordinatesEndsDispatchWithoutInventingSearchOrigin() {
        CustomerOrder order = orderRepository.saveAndFlush(new CustomerOrder(
                customer.getId(), restaurant.getId(), new BigDecimal("20.00")));
        order.changeStatus(OrderStatus.READY);
        orderRepository.saveAndFlush(order);
        lifecycleService.queueOrderReady(order.getId());

        dispatchOrchestrator.onOrderReady(new OrderReadyEvent(UUID.randomUUID(), order.getId()));

        assertEquals(DispatchJobStatus.EXHAUSTED,
                dispatchJobRepository.findById(order.getId()).orElseThrow().getStatus());
    }

    private boolean acceptAfter(CountDownLatch start, UUID offerId, UUID riderId) throws Exception {
        start.await();
        try {
            riderOfferService.acceptOffer(offerId, riderId, UserRole.RIDER);
            return true;
        } catch (ResponseStatusException exception) {
            return false;
        }
    }

    private OfferCreationResult createOfferAfter(CountDownLatch start, UUID orderId, UUID riderId) throws Exception {
        start.await();
        return riderOfferService.createOffer(orderId, riderId, 200);
    }

    private CustomerOrder readyOrder() {
        CustomerOrder order = new CustomerOrder(customer.getId(), restaurant.getId(), new BigDecimal("25.00"),
                new BigDecimal("13.082700"), new BigDecimal("80.270700"));
        order.changeStatus(OrderStatus.READY);
        order = orderRepository.saveAndFlush(order);
        lifecycleService.queueOrderReady(order.getId());
        return order;
    }

    private List<NearbyRiderResponse> nearby(AppUser... riders) {
        Instant now = clock.instant();
        java.util.ArrayList<NearbyRiderResponse> responses = new java.util.ArrayList<>();
        for (int index = 0; index < riders.length; index++) {
            AppUser rider = riders[index];
            RiderProfile profile = riderProfileRepository.findById(rider.getId()).orElseThrow();
            responses.add(new NearbyRiderResponse(rider.getId(), 13.08, 80.27,
                    100.0 + index * 100.0, now, profile.getCapacity()));
        }
        return List.copyOf(responses);
    }

    private AppUser createRider(int capacity) {
        AppUser rider = createUser(UserRole.RIDER);
        RiderProfile profile = new RiderProfile(rider.getId(), capacity);
        profile.recordLocationUpdate(clock.instant());
        riderProfileRepository.saveAndFlush(profile);
        return rider;
    }

    private AppUser createUser(UserRole role) {
        return userRepository.saveAndFlush(new AppUser(
                role.name().toLowerCase() + "-" + UUID.randomUUID() + "@example.com", "encoded", role));
    }

    private String jwt(AppUser user) {
        return jwtService.issueToken(new AuthenticatedUser(user));
    }
}
