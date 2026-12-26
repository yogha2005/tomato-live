package com.tomato.live.support.api;

import java.time.Instant;

public record SupportEvent(String type, String status, Instant occurredAt) {
}