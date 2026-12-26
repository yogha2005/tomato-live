package com.tomato.live.identity.application;

import com.tomato.live.identity.domain.AppUser;
import com.tomato.live.identity.domain.UserRole;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthenticatedUserTest {

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void roleMapsToSpringSecurityAuthority(UserRole role) {
        AuthenticatedUser user = new AuthenticatedUser(new AppUser("user@example.com", "hash", role));

        assertEquals(1, user.getAuthorities().size());
        assertTrue(user.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_" + role.name())));
    }
}