package com.tomato.live.dispatch.application;

import com.tomato.live.config.RabbitConfiguration;
import com.tomato.live.dispatch.domain.DispatchOutboxEvent;
import com.tomato.live.dispatch.messaging.OrderReadyEvent;
import com.tomato.live.dispatch.persistence.DispatchOutboxRepository;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Service
public class DispatchOutboxPublisher {

    private static final long CONFIRM_TIMEOUT_SECONDS = 5;

    private final DispatchOutboxRepository outboxRepository;
    private final RabbitTemplate rabbitTemplate;
    private final Clock clock;

    public DispatchOutboxPublisher(
            DispatchOutboxRepository outboxRepository,
            RabbitTemplate rabbitTemplate,
            Clock clock) {
        this.outboxRepository = outboxRepository;
        this.rabbitTemplate = rabbitTemplate;
        this.clock = clock;
    }

    public int publishDueEvents() {
        List<DispatchOutboxEvent> dueEvents = outboxRepository
                .findTop50ByPublishedAtIsNullAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(clock.instant());
        int published = 0;
        for (DispatchOutboxEvent event : dueEvents) {
            try {
                OrderReadyEvent payload = new OrderReadyEvent(event.getId(), event.getOrderId());
                CorrelationData correlation = new CorrelationData(event.getId() + "-" + java.util.UUID.randomUUID());
                rabbitTemplate.convertAndSend(RabbitConfiguration.EVENTS_EXCHANGE,
                        RabbitConfiguration.DISPATCH_ROUTING_KEY, payload, correlation);
                CorrelationData.Confirm confirm = correlation.getFuture()
                        .get(CONFIRM_TIMEOUT_SECONDS, TimeUnit.SECONDS);
                if (!confirm.isAck() || correlation.getReturned() != null) {
                    throw new IllegalStateException(confirm.getReason() == null
                            ? "RabbitMQ did not route the dispatch event" : confirm.getReason());
                }
                event.markPublished(clock.instant());
                outboxRepository.save(event);
                published++;
            } catch (Exception exception) {
                if (exception instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                event.recordFailure(clock.instant(), exception.getMessage());
                outboxRepository.save(event);
            }
        }
        return published;
    }
}