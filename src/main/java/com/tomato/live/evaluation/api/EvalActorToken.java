package com.tomato.live.evaluation.api;

import java.util.UUID;

public record EvalActorToken(UUID id, String token, Integer capacity) {

    public static EvalActorToken rider(UUID id, String token, int capacity) {
        return new EvalActorToken(id, token, capacity);
    }

    public static EvalActorToken account(UUID id, String token) {
        return new EvalActorToken(id, token, null);
    }
}