package com.tomato.live.dispatch.application;

import com.tomato.live.config.RabbitConfiguration;
import com.tomato.live.dispatch.domain.DispatchOutboxEvent;
import com.tomato.live.dispatch.messaging.OrderReadyEvent;
import com.tomato.live.dispatch.persistence.DispatchOutboxRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DispatchOutboxPublisherTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");

    @Mock
    private DispatchOutboxRepository outboxRepository;
    @Mock
    private RabbitTemplate rabbitTemplate;

    private DispatchOutboxPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new DispatchOutboxPublisher(outboxRepository, rabbitTemplate,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void publishesReadyEventAndMarksItOnlyAfterPositiveBrokerConfirm() {
        UUID orderId = UUID.randomUUID();
        DispatchOutboxEvent outboxEvent = new DispatchOutboxEvent(orderId, NOW);
        when(outboxRepository.findTop50ByPublishedAtIsNullAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(NOW))
                .thenReturn(List.of(outboxEvent));
        doAnswer(invocation -> {
            CorrelationData correlation = invocation.getArgument(3);
            correlation.getFuture().complete(new CorrelationData.Confirm(true, "ack"));
            return null;
        }).when(rabbitTemplate).convertAndSend(eq(RabbitConfiguration.EVENTS_EXCHANGE),
                eq(RabbitConfiguration.DISPATCH_ROUTING_KEY), any(OrderReadyEvent.class), any(CorrelationData.class));

        assertEquals(1, publisher.publishDueEvents());

        ArgumentCaptor<OrderReadyEvent> eventCaptor = ArgumentCaptor.forClass(OrderReadyEvent.class);
        verify(rabbitTemplate).convertAndSend(eq(RabbitConfiguration.EVENTS_EXCHANGE),
                eq(RabbitConfiguration.DISPATCH_ROUTING_KEY), eventCaptor.capture(), any(CorrelationData.class));
        assertEquals(orderId, eventCaptor.getValue().orderId());
        assertEquals(outboxEvent.getId(), eventCaptor.getValue().eventId());
        assertEquals(NOW, outboxEvent.getPublishedAt());
        verify(outboxRepository).save(outboxEvent);
    }

    @Test
    void unconfirmedPublishRemainsInOutboxForRetry() {
        DispatchOutboxEvent outboxEvent = new DispatchOutboxEvent(UUID.randomUUID(), NOW);
        when(outboxRepository.findTop50ByPublishedAtIsNullAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(NOW))
                .thenReturn(List.of(outboxEvent));
        doAnswer(invocation -> {
            CorrelationData correlation = invocation.getArgument(3);
            correlation.getFuture().complete(new CorrelationData.Confirm(false, "broker nack"));
            return null;
        }).when(rabbitTemplate).convertAndSend(eq(RabbitConfiguration.EVENTS_EXCHANGE),
                eq(RabbitConfiguration.DISPATCH_ROUTING_KEY), any(OrderReadyEvent.class), any(CorrelationData.class));

        assertEquals(0, publisher.publishDueEvents());

        assertEquals(null, outboxEvent.getPublishedAt());
        verify(outboxRepository).save(outboxEvent);
    }
}