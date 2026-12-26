package com.tomato.live.payment.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.order.domain.CustomerOrder;
import com.tomato.live.order.persistence.OrderRepository;
import com.tomato.live.payment.api.PaymentWebhookData;
import com.tomato.live.payment.api.PaymentWebhookRequest;
import com.tomato.live.payment.api.PaymentWebhookResponse;
import com.tomato.live.payment.domain.Payment;
import com.tomato.live.payment.domain.PaymentWebhookEvent;
import com.tomato.live.payment.domain.PaymentStatus;
import com.tomato.live.payment.domain.WebhookProcessingResult;
import com.tomato.live.payment.persistence.PaymentRepository;
import com.tomato.live.payment.persistence.PaymentWebhookEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class PaymentWebhookService {

    private static final String SUCCESS_EVENT_TYPE = "payment.succeeded";

    private final WebhookSignatureVerifier signatureVerifier;
    private final ObjectMapper objectMapper;
    private final PaymentWebhookEventRepository eventRepository;
    private final PaymentRepository paymentRepository;
    private final OrderRepository orderRepository;

    public PaymentWebhookService(
            WebhookSignatureVerifier signatureVerifier,
            ObjectMapper objectMapper,
            PaymentWebhookEventRepository eventRepository,
            PaymentRepository paymentRepository,
            OrderRepository orderRepository) {
        this.signatureVerifier = signatureVerifier;
        this.objectMapper = objectMapper;
        this.eventRepository = eventRepository;
        this.paymentRepository = paymentRepository;
        this.orderRepository = orderRepository;
    }

    @Transactional
    public PaymentWebhookResponse process(String signatureHeader, byte[] rawBody) {
        signatureVerifier.verify(signatureHeader, rawBody);
        PaymentWebhookRequest request = parseRequest(rawBody);
        validateEventEnvelope(request);
        String payloadHash = sha256(rawBody);

        var existingEvent = eventRepository.findById(request.id());
        if (existingEvent.isPresent()) {
            return duplicateResponse(existingEvent.get(), payloadHash);
        }

        if (!SUCCESS_EVENT_TYPE.equals(request.type())) {
            eventRepository.saveAndFlush(new PaymentWebhookEvent(request.id(), request.type(), payloadHash,
                    null, null, WebhookProcessingResult.IGNORED));
            return new PaymentWebhookResponse(request.id(), WebhookProcessingResult.IGNORED, false);
        }

        PaymentWebhookData data = parseSuccessData(request.data());
        UUID orderId = parseOrderId(data.orderId());
        BigDecimal amount = data.amount();
        if (amount.signum() <= 0) {
            throw new InvalidWebhookPayloadException("Payment amount must be greater than zero");
        }

        CustomerOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.NOT_FOUND, "Order was not found"));

        // Recheck after acquiring the order lock so concurrent deliveries for this order are serialized.
        existingEvent = eventRepository.findById(request.id());
        if (existingEvent.isPresent()) {
            return duplicateResponse(existingEvent.get(), payloadHash);
        }

        if (amount.compareTo(order.getTotal()) != 0) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY,
                    "Payment amount does not match the order total");
        }

        if (paymentRepository.existsByOrderIdAndStatus(orderId, PaymentStatus.SUCCEEDED)) {
            eventRepository.saveAndFlush(new PaymentWebhookEvent(request.id(), request.type(), payloadHash,
                    orderId, amount, WebhookProcessingResult.IGNORED));
            return new PaymentWebhookResponse(request.id(), WebhookProcessingResult.IGNORED, false);
        }

        eventRepository.saveAndFlush(new PaymentWebhookEvent(request.id(), request.type(), payloadHash,
                orderId, amount, WebhookProcessingResult.PROCESSED));
        paymentRepository.saveAndFlush(new Payment(orderId, request.id(), amount));
        return new PaymentWebhookResponse(request.id(), WebhookProcessingResult.PROCESSED, false);
    }

    private PaymentWebhookRequest parseRequest(byte[] rawBody) {
        try {
            return objectMapper.readValue(rawBody, PaymentWebhookRequest.class);
        } catch (IOException exception) {
            throw new InvalidWebhookPayloadException("Webhook body must be valid JSON");
        }
    }

    private void validateEventEnvelope(PaymentWebhookRequest request) {
        if (request == null || request.id() == null || request.id().isBlank() || request.id().length() > 200) {
            throw new InvalidWebhookPayloadException("Event id is required and must be at most 200 characters");
        }
        if (request.type() == null || request.type().isBlank() || request.type().length() > 120) {
            throw new InvalidWebhookPayloadException("Event type is required and must be at most 120 characters");
        }
    }

    private PaymentWebhookData parseSuccessData(JsonNode data) {
        if (data == null || !data.isObject()) {
            throw new InvalidWebhookPayloadException("Successful payment event data must be an object");
        }
        JsonNode orderId = data.get("order_id");
        JsonNode amount = data.get("amount");
        if (orderId == null || !orderId.isTextual() || amount == null || !amount.isNumber()) {
            throw new InvalidWebhookPayloadException(
                    "Successful payment event requires string order_id and numeric amount fields");
        }
        return new PaymentWebhookData(orderId.asText(), amount.decimalValue());
    }

    private UUID parseOrderId(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException exception) {
            throw new InvalidWebhookPayloadException("order_id must be a valid order UUID");
        }
    }

    private PaymentWebhookResponse duplicateResponse(PaymentWebhookEvent event, String requestHash) {
        if (!MessageDigest.isEqual(event.getPayloadHash().getBytes(StandardCharsets.US_ASCII),
                requestHash.getBytes(StandardCharsets.US_ASCII))) {
            throw new WebhookEventConflictException();
        }
        return new PaymentWebhookResponse(event.getEventId(), event.getProcessingResult(), true);
    }

    private String sha256(byte[] body) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}