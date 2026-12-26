package com.tomato.live.support.api;

import java.time.Instant;

public record DelayClassification(
        DelayReason reason,
        Instant observedSince,
        long elapsedSeconds,
        long thresholdSeconds,
        String evidence) {
}