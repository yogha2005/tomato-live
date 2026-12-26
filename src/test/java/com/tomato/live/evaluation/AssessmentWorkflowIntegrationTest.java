package com.tomato.live.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.dispatch.application.DispatchOrchestrator;
import com.tomato.live.dispatch.application.DispatchOutboxPublisher;
import com.tomato.live.dispatch.messaging.OrderReadyEvent;
import com.tomato.live.identity.api.RegisterRequest;
import com.tomato.live.identity.application.AuthenticatedUser;
import com.tomato.live.identity.application.JwtService;
import com.tomato.live.identity.domain.AppUser;
import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.identity.persistence.UserRepository;
import com.tomato.live.order.api.CreateOrderItemRequest;
import com.tomato.live.order.api.CreateOrderRequest;
import com.tomato.live.order.api.UpdateOrderStatusRequest;
import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.restaurant.domain.MenuItem;
import com.tomato.live.restaurant.persistence.MenuItemRepository;
import com.tomato.live.rider.api.NearbyRiderResponse;
import com.tomato.live.rider.api.RiderLocationRequest;
import com.tomato.live.rider.api.RiderLocationResponse;
import com.tomato.live.rider.application.RiderAvailabilityService;
import com.tomato.live.rider.application.RiderLocationService;
import com.tomato.live.rider.domain.RiderProfile;
import com.tomato.live.rider.persistence.RiderProfileRepository;
import com.tomato.live.tracking.api.RiderLocationSnapshot;
import com.tomato.live.tracking.application.RiderLocationLookup;
import com.tomato.live.tracking.application.TrackingEventPublisher;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AssessmentWorkflowIntegrationTest {

    private static final String WEBHOOK_SECRET = "whsec_aiopen_r2_test";

    @Autowired
    private org.springframework.test.web.servlet.MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private MenuItemRepository menuItemRepository;
    @Autowired
    private RiderProfileRepository riderProfileRepository;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private DispatchOutboxPublisher outboxPublisher;
    @Autowired
    private DispatchOrchestrator dispatchOrchestrator;
    @Autowired
    private TrackingEventPublisher trackingEventPublisher;
    @Autowired
    private TransactionTemplate transactionTemplate;
    @MockBean
    private RabbitTemplate rabbitTemplate;
    @MockBean
    private RiderAvailabilityService riderAvailabilityService;
    @MockBean
    private RiderLocationService riderLocationService;
    @MockBean
    private RiderLocationLookup riderLocationLookup;

    @Test
    void completesCustomerToDeliveryWorkflowWithPersistedSupportEvidence() throws Exception {
        AppUser restaurant = createUser(UserRole.RESTAURANT);
        AppUser rider = createUser(UserRole.RIDER);
        RiderProfile riderProfile = new RiderProfile(rider.getId(), 2);
        riderProfile.recordLocationUpdate(Instant.now());
        riderProfileRepository.saveAndFlush(riderProfile);
        MenuItem menuItem = menuItemRepository.saveAndFlush(new MenuItem(restaurant.getId(),
                "Evaluation meal", new BigDecimal("250.00")));

        String registrationJson = objectMapper.writeValueAsString(new RegisterRequest(
                "assessment-customer-" + UUID.randomUUID() + "@example.com", "assessment-password-123"));
        String registrationResponse = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(registrationJson))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String customerToken = objectMapper.readTree(registrationResponse).get("accessToken").asText();
        String restaurantToken = token(restaurant);
        String riderToken = token(rider);

        CreateOrderRequest createRequest = new CreateOrderRequest(restaurant.getId(),
                List.of(new CreateOrderItemRequest(menuItem.getId(), 2)),
                new BigDecimal("13.1000"), new BigDecimal("80.3000"));
        MvcResult createResult = mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + customerToken)
                        .header("Idempotency-Key", "assessment-e2e-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PLACED"))
                .andExpect(jsonPath("$.total").value(500.0))
                .andReturn();
        UUID orderId = UUID.fromString(objectMapper.readTree(createResult.getResponse().getContentAsString())
                .get("id").asText());

        postSignedPayment(orderId, "500.00");
        String acceptedJson = objectMapper.writeValueAsString(new UpdateOrderStatusRequest(OrderStatus.ACCEPTED));
        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header("Authorization", "Bearer " + restaurantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(acceptedJson))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        String readyJson = objectMapper.writeValueAsString(new UpdateOrderStatusRequest(OrderStatus.READY));
        mockMvc.perform(post("/api/orders/{id}/status", orderId)
                        .header("Authorization", "Bearer " + restaurantToken)
                        .contentType(MediaType.APPLICATION_JSON).content(readyJson))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("READY"));

        List<OrderReadyEvent> publishedEvents = new CopyOnWriteArrayList<>();
        doAnswer(invocation -> {
            OrderReadyEvent event = invocation.getArgument(2);
            CorrelationData correlation = invocation.getArgument(3);
            publishedEvents.add(event);
            correlation.getFuture().complete(new CorrelationData.Confirm(true, "confirmed"));
            return null;
        }).when(rabbitTemplate).convertAndSend(any(String.class), any(String.class),
                any(OrderReadyEvent.class), any(CorrelationData.class));
        assertTrue(outboxPublisher.publishDueEvents() >= 1);
        OrderReadyEvent readyEvent = publishedEvents.stream().filter(event -> event.orderId().equals(orderId))
                .findFirst().orElseThrow();
        when(riderAvailabilityService.findAllNearbyAvailableRiders(anyDouble(), anyDouble(), anyDouble()))
                .thenReturn(List.of(new NearbyRiderResponse(rider.getId(), 13.0827, 80.2707,
                        100, riderProfile.getLastLocationUpdate(), riderProfile.getCapacity())));
        dispatchOrchestrator.onOrderReady(readyEvent);
        dispatchOrchestrator.onOrderReady(readyEvent); // duplicate delivery must remain idempotent

        MvcResult offersResult = mockMvc.perform(get("/api/riders/{id}/offers", rider.getId())
                        .header("Authorization", "Bearer " + riderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offers.length()").value(1))
                .andReturn();
        UUID offerId = UUID.fromString(objectMapper.readTree(offersResult.getResponse().getContentAsString())
                .get("offers").get(0).get("offer_id").asText());
        mockMvc.perform(post("/api/riders/{id}/offers/{offerId}/accept", rider.getId(), offerId)
                        .header("Authorization", "Bearer " + riderToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.assigned_rider_id").value(rider.getId().toString()));

        RiderLocationRequest locationRequest = new RiderLocationRequest(
                new BigDecimal("13.0900"), new BigDecimal("80.2800"));
        when(riderLocationService.updateLocation(eq(rider.getId()), eq(rider.getId()),
                eq(UserRole.RIDER), any(RiderLocationRequest.class)))
                .thenReturn(new RiderLocationResponse(rider.getId(), locationRequest.lat(), locationRequest.lng(),
                        Instant.now(), true));
        mockMvc.perform(post("/api/riders/{id}/location", rider.getId())
                        .header("Authorization", "Bearer " + riderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(locationRequest)))
                .andExpect(status().isOk());
        when(riderLocationLookup.findLatest(eq(rider.getId()), any(Instant.class)))
                .thenReturn(java.util.Optional.of(new RiderLocationSnapshot(rider.getId(),
                        locationRequest.lat(), locationRequest.lng(), Instant.now())));
        transactionTemplate.executeWithoutResult(transaction -> trackingEventPublisher.riderLocationChanged(rider.getId()));

        MvcResult trackingResult = mockMvc.perform(get("/api/orders/{id}/track", orderId)
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                        .contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM))
                .andReturn();
        assertTrue(trackingResult.getRequest().isAsyncStarted());

        for (OrderStatus status : List.of(OrderStatus.PICKED_UP, OrderStatus.DELIVERED)) {
            mockMvc.perform(post("/api/orders/{id}/status", orderId)
                            .header("Authorization", "Bearer " + riderToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new UpdateOrderStatusRequest(status))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value(status.name()));
        }
        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new com.tomato.live.support.api.SupportAskRequest(
                                orderId, "What is my current order status?"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("RULE_BASED"))
                .andExpect(jsonPath("$.order.status").value("DELIVERED"))
                .andExpect(jsonPath("$.order.paymentStatus").value("SUCCEEDED"))
                .andExpect(jsonPath("$.order.events.length()").value(6));
    }

    private void postSignedPayment(UUID orderId, String amount) throws Exception {
        String eventId = "assessment-payment-" + UUID.randomUUID();
        byte[] body = ("{\"id\":\"" + eventId + "\",\"type\":\"payment.succeeded\","
                + "\"data\":{\"order_id\":\"" + orderId + "\",\"amount\":" + amount + "}}")
                .getBytes(StandardCharsets.UTF_8);
        long timestamp = Instant.now().getEpochSecond();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(WEBHOOK_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
        String signature = java.util.HexFormat.of().formatHex(mac.doFinal(body));
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", "t=" + timestamp + ",v1=" + signature)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    private AppUser createUser(UserRole role) {
        return userRepository.saveAndFlush(new AppUser(
                role.name().toLowerCase() + "-" + UUID.randomUUID() + "@example.com", "encoded", role));
    }

    private String token(AppUser user) {
        return jwtService.issueToken(new AuthenticatedUser(user));
    }
}