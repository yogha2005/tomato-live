package com.tomato.live.identity.application;

import com.tomato.live.identity.domain.AppUser;
import com.tomato.live.identity.domain.UserRole;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtServiceTest {

    private static final String SIGNING_SECRET = Base64.getEncoder().encodeToString(
            "tomato-live-test-signing-key-with-at-least-32-bytes".getBytes());

    private final JwtService jwtService = new JwtService(SIGNING_SECRET, Duration.ofMinutes(30));

    @Test
    void issuedTokenContainsTheUserSubjectAndIsValid() {
        AuthenticatedUser user = new AuthenticatedUser(
                new AppUser("customer@example.com", "encoded", UserRole.CUSTOMER));

        String token = jwtService.issueToken(user);

        assertEquals("customer@example.com", jwtService.extractSubject(token));
        assertTrue(jwtService.isTokenValid(token, user));
    }

    @Test
    void tokenSignedByDifferentKeyIsRejected() {
        AuthenticatedUser user = new AuthenticatedUser(
                new AppUser("customer@example.com", "encoded", UserRole.CUSTOMER));
        String token = jwtService.issueToken(user);
        String otherSecret = Base64.getEncoder().encodeToString(
                "a-different-test-signing-key-at-least-32-bytes".getBytes());
        JwtService verifier = new JwtService(otherSecret, Duration.ofMinutes(30));

        assertThrows(JwtException.class, () -> verifier.extractSubject(token));
    }
}