package com.tomato.live.order.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.identity.application.AuthenticatedUser;
import com.tomato.live.identity.application.JwtService;
import com.tomato.live.identity.domain.AppUser;
import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.identity.persistence.UserRepository;
import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.order.persistence.OrderRepository;
import com.tomato.live.dispatch.persistence.DispatchJobRepository;
import com.tomato.live.dispatch.persistence.DispatchOutboxRepository;
import com.tomato.live.payment.application.PaymentWebhookService;
import com.tomato.live.restaurant.domain.MenuItem;
import com.tomato.live.restaurant.persistence.MenuItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrderApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private MenuItemRepository menuItemRepository;
    @Autowired
    private OrderRepository orderRepository;
        @Autowired
        private DispatchJobRepository dispatchJobRepository;
        @Autowired
        private DispatchOutboxRepository dispatchOutboxRepository;
        @Autowired
        private PaymentWebhookService paymentWebhookService;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private AppUser customer;
    private AppUser otherCustomer;
    private AppUser restaurant;
    private AppUser administrator;
    private MenuItem menuItem;
    private String customerToken;
    private String otherCustomerToken;
    private String restaurantToken;
    private String administratorToken;

    @BeforeEach
    void setUp() {
        customer = createUser(UserRole.CUSTOMER);
        otherCustomer = createUser(UserRole.CUSTOMER);
        restaurant = createUser(UserRole.RESTAURANT);
        administrator = createUser(UserRole.ADMIN);
        menuItem = menuItemRepository.saveAndFlush(
                new MenuItem(restaurant.getId(), "Tomato soup", new BigDecimal("12.50")));
        customerToken = tokenFor(customer);
        otherCustomerToken = tokenFor(otherCustomer);
        restaurantToken = tokenFor(restaurant);
        administratorToken = tokenFor(administrator);
    }

    @Test
    void customerCreatesOrderWithDatabaseMenuPriceAndItems() throws Exception {
        mockMvc.perform(createRequest(customerToken, "order-create-1"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.status").value("PLACED"))
                .andExpect(jsonPath("$.total").value(25.0))
                .andExpect(jsonPath("$.items[0].name").value("Tomato soup"))
                .andExpect(jsonPath("$.items[0].quantity").value(2));
    }

    @Test
    void repeatedIdempotencyKeyReturnsExistingOrderWithoutCreatingAnother() throws Exception {
        long before = orderRepository.count();
        String first = mockMvc.perform(createRequest(customerToken, "order-idempotent-1"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String second = mockMvc.perform(createRequest(customerToken, "order-idempotent-1"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        assertEquals(objectMapper.readTree(first).get("id").asText(),
                objectMapper.readTree(second).get("id").asText());
        assertEquals(before + 1, orderRepository.count());
    }

    @Test
    void reusingIdempotencyKeyForDifferentRequestConflicts() throws Exception {
        mockMvc.perform(createRequest(customerToken, "order-key-reused"))
                .andExpect(status().isCreated());

        String differentRequest = objectMapper.writeValueAsString(new CreateOrderRequest(
                restaurant.getId(), java.util.List.of(new CreateOrderItemRequest(menuItem.getId(), 3))));
        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + customerToken)
                        .header("Idempotency-Key", "order-key-reused")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(differentRequest))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    void missingIdempotencyKeyIsAClientError() throws Exception {
        mockMvc.perform(post("/api/orders")
                        .header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createOrderJson()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.Idempotency-Key").exists());
    }

    @Test
    void onlyCustomersCanCreateOrders() throws Exception {
        mockMvc.perform(createRequest(restaurantToken, "restaurant-cannot-order"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void unauthenticatedUserCannotCreateOrder() throws Exception {
        mockMvc.perform(createRequest(null, "no-auth-order"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void statusTransitionsRejectSkippedStatesAndAllowRestaurantSequence() throws Exception {
        String orderId = createOrderAndGetId("order-state-1");
        updateStatus(orderId, administratorToken, OrderStatus.READY)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        updateStatus(orderId, restaurantToken, OrderStatus.ACCEPTED)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Order cannot be accepted before successful payment"));

        sendSuccessfulPayment(orderId);

        updateStatus(orderId, restaurantToken, OrderStatus.ACCEPTED)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        updateStatus(orderId, restaurantToken, OrderStatus.READY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"));
        assertEquals("QUEUED", dispatchJobRepository.findById(UUID.fromString(orderId)).orElseThrow()
                .getStatus().name());
        assertTrue(dispatchOutboxRepository.existsByOrderId(UUID.fromString(orderId)));
    }

    @Test
    void customerCanCancelOwnPlacedOrderButCannotAcceptIt() throws Exception {
        String orderId = createOrderAndGetId("order-cancel-1");
        updateStatus(orderId, customerToken, OrderStatus.ACCEPTED)
                .andExpect(status().isForbidden());
        updateStatus(orderId, customerToken, OrderStatus.CANCELLED)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }

    @Test
    void ownerCanRetrieveOrderButAnotherCustomerCannot() throws Exception {
        String orderId = createOrderAndGetId("order-get-1");
        mockMvc.perform(get("/api/orders/{id}", orderId)
                        .header("Authorization", "Bearer " + customerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId))
                .andExpect(jsonPath("$.status").value("PLACED"))
                .andExpect(jsonPath("$.total").value(25.0));

        mockMvc.perform(get("/api/orders/{id}", orderId)
                        .header("Authorization", "Bearer " + otherCustomerToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void invalidTransitionDoesNotChangePersistedState() throws Exception {
        String orderId = createOrderAndGetId("order-invalid-state");
        updateStatus(orderId, administratorToken, OrderStatus.DELIVERED)
                .andExpect(status().isConflict());
        assertEquals(OrderStatus.PLACED,
                orderRepository.findById(UUID.fromString(orderId)).orElseThrow().getStatus());
    }

    private AppUser createUser(UserRole role) {
        return userRepository.saveAndFlush(new AppUser(
                role.name().toLowerCase() + "-" + UUID.randomUUID() + "@example.com",
                passwordEncoder.encode("integration-test-password"), role));
    }

    private String tokenFor(AppUser user) {
        return jwtService.issueToken(new AuthenticatedUser(user));
    }

    private String createOrderAndGetId(String key) throws Exception {
        MvcResult result = mockMvc.perform(createRequest(customerToken, key))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        return body.get("id").asText();
    }

    private org.springframework.test.web.servlet.ResultActions updateStatus(
            String orderId, String token, OrderStatus requested) throws Exception {
        String request = objectMapper.writeValueAsString(new UpdateOrderStatusRequest(requested));
        return mockMvc.perform(post("/api/orders/{id}/status", orderId)
                .header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(request));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder createRequest(
            String token, String idempotencyKey) throws Exception {
        var request = post("/api/orders")
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(createOrderJson());
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request;
    }

    private String createOrderJson() throws Exception {
        return objectMapper.writeValueAsString(new CreateOrderRequest(
                restaurant.getId(), java.util.List.of(new CreateOrderItemRequest(menuItem.getId(), 2))));
    }

        private void sendSuccessfulPayment(String orderId) throws Exception {
                String eventId = "order-test-payment-" + UUID.randomUUID();
                byte[] body = ("{\"id\":\"" + eventId + "\",\"type\":\"payment.succeeded\","
                                + "\"data\":{\"order_id\":\"" + orderId + "\",\"amount\":25.00}}")
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                long timestamp = java.time.Instant.now().getEpochSecond();
                javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
                mac.init(new javax.crypto.spec.SecretKeySpec(
                                "whsec_aiopen_r2_test".getBytes(java.nio.charset.StandardCharsets.UTF_8), "HmacSHA256"));
                mac.update((timestamp + ".").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                String signature = java.util.HexFormat.of().formatHex(mac.doFinal(body));
                paymentWebhookService.process("t=" + timestamp + ",v1=" + signature, body);
        }
}