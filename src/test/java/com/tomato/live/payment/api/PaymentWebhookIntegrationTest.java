package com.tomato.live.payment.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.identity.application.AuthenticatedUser;
import com.tomato.live.identity.application.JwtService;
import com.tomato.live.identity.domain.AppUser;
import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.identity.persistence.UserRepository;
import com.tomato.live.order.api.UpdateOrderStatusRequest;
import com.tomato.live.order.domain.CustomerOrder;
import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.order.persistence.OrderRepository;
import com.tomato.live.payment.domain.PaymentStatus;
import com.tomato.live.payment.domain.WebhookProcessingResult;
import com.tomato.live.payment.persistence.PaymentRepository;
import com.tomato.live.payment.persistence.PaymentWebhookEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentWebhookIntegrationTest {

    private static final String WEBHOOK_SECRET = "whsec_aiopen_r2_test";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private PaymentWebhookEventRepository eventRepository;
    @Autowired
    private JwtService jwtService;

    private AppUser restaurant;
    private CustomerOrder order;

    @BeforeEach
    void setUp() {
                paymentRepository.deleteAllInBatch();
                eventRepository.deleteAllInBatch();
        restaurant = userRepository.saveAndFlush(new AppUser(
                "restaurant-" + UUID.randomUUID() + "@example.com", "encoded-password", UserRole.RESTAURANT));
        AppUser customer = userRepository.saveAndFlush(new AppUser(
                "customer-" + UUID.randomUUID() + "@example.com", "encoded-password", UserRole.CUSTOMER));
        order = orderRepository.saveAndFlush(new CustomerOrder(
                customer.getId(), restaurant.getId(), new BigDecimal("500.00")));
    }

    @Test
    void signedPaymentSucceededEventPersistsPayment() throws Exception {
        sendEvent(successBody("evt-success-" + UUID.randomUUID(), order.getId(), "500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("PROCESSED"))
                .andExpect(jsonPath("$.duplicate").value(false));

        assertEquals(1, paymentRepository.count());
        assertEquals(PaymentStatus.SUCCEEDED, paymentRepository.findAll().get(0).getStatus());
    }

    @Test
    void sameEventIdIsProcessedOnlyOnce() throws Exception {
        String eventId = "evt-duplicate-" + UUID.randomUUID();
        byte[] body = successBody(eventId, order.getId(), "500");

        sendEvent(body).andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(false));
        sendEvent(body).andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(true));

        assertEquals(1, paymentRepository.count());
        assertEquals(1, eventRepository.count());
    }

    @Test
    void reusedEventIdWithDifferentPayloadIsRejected() throws Exception {
        String eventId = "evt-conflict-" + UUID.randomUUID();
        sendEvent(successBody(eventId, order.getId(), "500")).andExpect(status().isOk());

        sendEvent(successBody(eventId, order.getId(), "501"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
        assertEquals(1, paymentRepository.count());
    }

    @Test
    void invalidSignatureIsRejectedWithoutPersistence() throws Exception {
        byte[] body = successBody("evt-bad-signature-" + UUID.randomUUID(), order.getId(), "500");
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", "t=" + Instant.now().getEpochSecond() + ",v1=" + "0".repeat(64))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
        assertEquals(0, paymentRepository.count());
        assertEquals(0, eventRepository.count());
    }

    @Test
    void unsupportedEventIsRecordedAsIgnoredAndHasNoPaymentSideEffect() throws Exception {
        String eventId = "evt-unsupported-" + UUID.randomUUID();
        byte[] body = ("{\"id\":\"" + eventId + "\",\"type\":\"payment.refunded\",\"data\":{}}")
                .getBytes(StandardCharsets.UTF_8);

        sendEvent(body)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result").value("IGNORED"));

        assertEquals(0, paymentRepository.count());
        assertEquals(WebhookProcessingResult.IGNORED,
                eventRepository.findById(eventId).orElseThrow().getProcessingResult());
    }

    @Test
    void succeededEventForUnknownOrderIsRejected() throws Exception {
        sendEvent(successBody("evt-missing-order-" + UUID.randomUUID(), UUID.randomUUID(), "500"))
                .andExpect(status().isNotFound());
        assertEquals(0, paymentRepository.count());
        assertEquals(0, eventRepository.count());
    }

    @Test
    void amountMismatchIsRejectedWithoutRecordingPayment() throws Exception {
        sendEvent(successBody("evt-amount-mismatch-" + UUID.randomUUID(), order.getId(), "499"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422));
        assertEquals(0, paymentRepository.count());
        assertEquals(0, eventRepository.count());
    }

    @Test
    void restaurantCannotAcceptUntilSuccessfulPaymentThenCanAccept() throws Exception {
        String restaurantToken = jwtService.issueToken(new AuthenticatedUser(restaurant));
        String statusRequest = objectMapper.writeValueAsString(new UpdateOrderStatusRequest(OrderStatus.ACCEPTED));
        mockMvc.perform(post("/api/orders/{id}/status", order.getId())
                        .header("Authorization", "Bearer " + restaurantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusRequest))
                .andExpect(status().isConflict());
        assertEquals(OrderStatus.PLACED, orderRepository.findById(order.getId()).orElseThrow().getStatus());

        sendEvent(successBody("evt-pay-before-accept-" + UUID.randomUUID(), order.getId(), "500"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/orders/{id}/status", order.getId())
                        .header("Authorization", "Bearer " + restaurantToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(statusRequest))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
    }

    @Test
    void malformedSupportedEventIsRejectedSafely() throws Exception {
        String eventId = "evt-invalid-data-" + UUID.randomUUID();
        byte[] body = ("{\"id\":\"" + eventId + "\",\"type\":\"payment.succeeded\",\"data\":{}}")
                .getBytes(StandardCharsets.UTF_8);
        sendEvent(body).andExpect(status().isBadRequest());
        assertEquals(0, paymentRepository.count());
        assertEquals(0, eventRepository.count());
    }

    private org.springframework.test.web.servlet.ResultActions sendEvent(byte[] rawBody) throws Exception {
        long timestamp = Instant.now().getEpochSecond();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(WEBHOOK_SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        mac.update((timestamp + ".").getBytes(StandardCharsets.UTF_8));
        String signature = HexFormat.of().formatHex(mac.doFinal(rawBody));
        return mockMvc.perform(post("/api/payments/webhook")
                .header("X-Signature", "t=" + timestamp + ",v1=" + signature)
                .contentType(MediaType.APPLICATION_JSON)
                .content(rawBody));
    }

    private byte[] successBody(String eventId, UUID orderId, String amount) {
        return ("{\"id\":\"" + eventId + "\",\"type\":\"payment.succeeded\","
                + "\"data\":{\"order_id\":\"" + orderId + "\",\"amount\":" + amount + "}}")
                .getBytes(StandardCharsets.UTF_8);
    }
}