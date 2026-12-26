package com.tomato.live.tracking.application;

import com.tomato.live.tracking.api.TrackingUpdate;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.function.Supplier;

@Component
public class TrackingSubscriptionRegistry {

    private static final long SSE_TIMEOUT_MILLIS = 0L;
    private final ConcurrentHashMap<UUID, Set<SseEmitter>> subscriptions = new ConcurrentHashMap<>();
    private final Supplier<SseEmitter> emitterFactory;

    public TrackingSubscriptionRegistry() {
        this(() -> new SseEmitter(SSE_TIMEOUT_MILLIS));
    }

    TrackingSubscriptionRegistry(Supplier<SseEmitter> emitterFactory) {
        this.emitterFactory = emitterFactory;
    }

    public SseEmitter subscribe(UUID orderId) {
        SseEmitter emitter = emitterFactory.get();
        Set<SseEmitter> emitters = subscriptions.computeIfAbsent(orderId, ignored -> new CopyOnWriteArraySet<>());
        emitters.add(emitter);
        emitter.onCompletion(() -> remove(orderId, emitter));
        emitter.onTimeout(() -> remove(orderId, emitter));
        emitter.onError(ignored -> remove(orderId, emitter));
        return emitter;
    }

    public void publish(TrackingUpdate update) {
        Set<SseEmitter> emitters = subscriptions.get(update.orderId());
        if (emitters == null) {
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event()
                        .id(UUID.randomUUID().toString())
                        .name(update.eventType().name().toLowerCase(java.util.Locale.ROOT))
                        .data(update));
                if (update.terminal()) {
                    emitter.complete();
                    remove(update.orderId(), emitter);
                }
            } catch (IOException | IllegalStateException exception) {
                emitter.completeWithError(exception);
                remove(update.orderId(), emitter);
            }
        }
    }

    public int subscriberCount(UUID orderId) {
        Set<SseEmitter> emitters = subscriptions.get(orderId);
        return emitters == null ? 0 : emitters.size();
    }

    public void complete(UUID orderId, SseEmitter emitter) {
        emitter.complete();
        remove(orderId, emitter);
    }

    private void remove(UUID orderId, SseEmitter emitter) {
        Set<SseEmitter> emitters = subscriptions.get(orderId);
        if (emitters != null) {
            emitters.remove(emitter);
            if (emitters.isEmpty()) {
                subscriptions.remove(orderId, emitters);
            }
        }
    }
}