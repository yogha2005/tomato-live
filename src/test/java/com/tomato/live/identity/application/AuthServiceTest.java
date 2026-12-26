package com.tomato.live.identity.application;

import com.tomato.live.identity.api.RegisterRequest;
import com.tomato.live.identity.api.TokenResponse;
import com.tomato.live.identity.domain.AppUser;
import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.identity.persistence.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthenticationManager authenticationManager;
    @Mock
    private JwtService jwtService;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, passwordEncoder, authenticationManager,
                jwtService, Duration.ofHours(1));
    }

    @Test
    void registrationCreatesCustomerAndReturnsJwt() {
        when(userRepository.existsByEmailIgnoreCase("person@example.com")).thenReturn(false);
        when(passwordEncoder.encode("a-strong-password-123")).thenReturn("bcrypt-hash");
        when(userRepository.saveAndFlush(any(AppUser.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(jwtService.issueToken(any(AuthenticatedUser.class))).thenReturn("signed.jwt.token");

        TokenResponse response = authService.registerCustomer(
                new RegisterRequest(" Person@Example.com ", "a-strong-password-123"));

        ArgumentCaptor<AppUser> userCaptor = ArgumentCaptor.forClass(AppUser.class);
        verify(userRepository).saveAndFlush(userCaptor.capture());
        assertEquals("person@example.com", userCaptor.getValue().getEmail());
        assertEquals("bcrypt-hash", userCaptor.getValue().getPasswordHash());
        assertEquals(UserRole.CUSTOMER, userCaptor.getValue().getRole());
        assertEquals("signed.jwt.token", response.accessToken());
        assertEquals(UserRole.CUSTOMER, response.role());
        assertNotNull(response.expiresAt());
    }

    @Test
    void registrationRejectsAnExistingEmail() {
        when(userRepository.existsByEmailIgnoreCase("person@example.com")).thenReturn(true);

        assertThrows(EmailAlreadyRegisteredException.class, () -> authService.registerCustomer(
                new RegisterRequest("person@example.com", "a-strong-password-123")));
    }
}