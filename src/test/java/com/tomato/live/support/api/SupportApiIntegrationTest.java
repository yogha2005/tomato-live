package com.tomato.live.support.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.identity.application.AuthenticatedUser;
import com.tomato.live.identity.application.JwtService;
import com.tomato.live.identity.domain.AppUser;
import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.identity.persistence.UserRepository;
import com.tomato.live.order.domain.CustomerOrder;
import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.order.domain.OrderStatusEvent;
import com.tomato.live.order.persistence.OrderRepository;
import com.tomato.live.order.persistence.OrderStatusEventRepository;
import com.tomato.live.payment.domain.Payment;
import com.tomato.live.payment.domain.PaymentWebhookEvent;
import com.tomato.live.payment.domain.WebhookProcessingResult;
import com.tomato.live.payment.persistence.PaymentRepository;
import com.tomato.live.payment.persistence.PaymentWebhookEventRepository;
import com.tomato.live.rider.application.RiderLocationService;
import com.tomato.live.rider.domain.RiderProfile;
import com.tomato.live.rider.persistence.RiderProfileRepository;
import com.tomato.live.tracking.api.RiderLocationSnapshot;
import com.tomato.live.tracking.application.RiderLocationLookup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SupportApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private OrderStatusEventRepository statusEventRepository;
    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private PaymentWebhookEventRepository webhookEventRepository;
    @Autowired
    private RiderProfileRepository riderProfileRepository;
    @Autowired
    private JwtService jwtService;
    @MockBean
    private RiderLocationLookup riderLocationLookup;

    private AppUser customer;
    private AppUser otherCustomer;
    private AppUser admin;
    private AppUser restaurant;
    private CustomerOrder order;
    private String customerToken;
    private String otherCustomerToken;
    private String adminToken;

    @BeforeEach
    void setUp() {
        customer = createUser(UserRole.CUSTOMER);
        otherCustomer = createUser(UserRole.CUSTOMER);
        admin = createUser(UserRole.ADMIN);
        restaurant = createUser(UserRole.RESTAURANT);
        customerToken = jwt(customer);
        otherCustomerToken = jwt(otherCustomer);
        adminToken = jwt(admin);

        order = orderRepository.saveAndFlush(new CustomerOrder(customer.getId(), restaurant.getId(),
                new BigDecimal("42.50"), new BigDecimal("13.100000"), new BigDecimal("80.300000")));
        Instant placedAt = Instant.now().minusSeconds(3600);
        Instant acceptedAt = Instant.now().minusSeconds(2400);
        order.changeStatus(OrderStatus.ACCEPTED);
        orderRepository.saveAndFlush(order);
        statusEventRepository.saveAndFlush(new OrderStatusEvent(order.getId(), OrderStatus.PLACED,
                customer.getId(), placedAt));
        statusEventRepository.saveAndFlush(new OrderStatusEvent(order.getId(), OrderStatus.ACCEPTED,
                restaurant.getId(), acceptedAt));
        saveSuccessfulPayment(order.getId(), new BigDecimal("42.50"));
    }

    @Test
    void customerGetsActualOrderPaymentAndStatusHistoryData() throws Exception {
        mockMvc.perform(ask(customerToken, order.getId(), "What is my current order status?"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("RULE_BASED"))
                .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("ACCEPTED")))
                .andExpect(jsonPath("$.order.orderId").value(order.getId().toString()))
                .andExpect(jsonPath("$.order.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.order.paymentStatus").value("SUCCEEDED"))
                .andExpect(jsonPath("$.order.restaurantId").value(restaurant.getId().toString()))
                .andExpect(jsonPath("$.order.events.length()").value(3));
    }

    @Test
    void lateQuestionReturnsEvidenceBasedPreparationDelay() throws Exception {
        mockMvc.perform(ask(customerToken, order.getId(), "Why is my order late?"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delay.reason").value("RESTAURANT_PREPARATION_DELAY"))
                .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("ACCEPTED")));
    }

    @Test
    void customerCannotAskAboutAnotherCustomersOrder() throws Exception {
        mockMvc.perform(ask(otherCustomerToken, order.getId(), "Where is my order?"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void adminCanAskForOperationalOrderData() throws Exception {
        mockMvc.perform(ask(adminToken, order.getId(), "Why is this order late?"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.delay.reason").value("RESTAURANT_PREPARATION_DELAY"))
                .andExpect(jsonPath("$.order.events.length()").value(3));
    }

    @Test
    void missingOrderReturnsNotFound() throws Exception {
        mockMvc.perform(ask(customerToken, UUID.randomUUID(), "What is my status?"))
                .andExpect(status().isNotFound());
    }

    @Test
    void assignedRiderLocationIsOmittedWhenRedisHasNoLocation() throws Exception {
        AppUser rider = createUser(UserRole.RIDER);
        RiderProfile profile = new RiderProfile(rider.getId(), 2);
        profile.recordLocationUpdate(Instant.now());
        riderProfileRepository.saveAndFlush(profile);
        CustomerOrder pickedUpOrder = orderRepository.findById(order.getId()).orElseThrow();
        pickedUpOrder.assignRider(rider.getId());
        pickedUpOrder.changeStatus(OrderStatus.PICKED_UP);
        orderRepository.saveAndFlush(pickedUpOrder);
        statusEventRepository.saveAndFlush(new OrderStatusEvent(pickedUpOrder.getId(), OrderStatus.PICKED_UP,
                rider.getId(), Instant.now()));
        when(riderLocationLookup.findLatest(eq(rider.getId()), eq(profile.getLastLocationUpdate())))
                .thenReturn(Optional.empty());

        mockMvc.perform(ask(customerToken, order.getId(), "Where is my rider?"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.order.assignedRiderId").value(rider.getId().toString()))
                .andExpect(jsonPath("$.order.riderLocation").doesNotExist())
                .andExpect(jsonPath("$.order.eta").doesNotExist())
                .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("no latest location")));
    }

    @Test
    void unauthenticatedCustomerCannotAskSupport() throws Exception {
        mockMvc.perform(ask(null, order.getId(), "What is my status?"))
                .andExpect(status().isUnauthorized());
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder ask(
            String token, UUID orderId, String question) throws Exception {
        var request = post("/api/support/ask")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new SupportAskRequest(orderId, question)));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return request;
    }

    private void saveSuccessfulPayment(UUID orderId, BigDecimal amount) {
        String eventId = "support-payment-" + UUID.randomUUID();
        webhookEventRepository.saveAndFlush(new PaymentWebhookEvent(eventId, "payment.succeeded",
                "a".repeat(64), orderId, amount, WebhookProcessingResult.PROCESSED));
        paymentRepository.saveAndFlush(new Payment(orderId, eventId, amount));
    }

    private AppUser createUser(UserRole role) {
        return userRepository.saveAndFlush(new AppUser(
                role.name().toLowerCase() + "-" + UUID.randomUUID() + "@example.com", "encoded", role));
    }

    private String jwt(AppUser user) {
        return jwtService.issueToken(new AuthenticatedUser(user));
    }
}