package com.tomato.live.identity.api;

import com.tomato.live.identity.domain.UserRole;

import java.time.Instant;
import java.util.UUID;

public record TokenResponse(
        String accessToken,
        String tokenType,
        Instant expiresAt,
        UUID userId,
        String email,
        UserRole role) {
}