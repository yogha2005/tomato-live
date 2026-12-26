package com.tomato.live.dispatch.messaging;

import java.util.UUID;

public record OrderReadyEvent(UUID eventId, UUID orderId) {
}