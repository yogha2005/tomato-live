package com.tomato.live.identity.application;

import com.tomato.live.identity.api.LoginRequest;
import com.tomato.live.identity.api.RegisterRequest;
import com.tomato.live.identity.api.TokenResponse;
import com.tomato.live.identity.domain.AppUser;
import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.identity.persistence.UserRepository;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final Duration tokenExpiration;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            AuthenticationManager authenticationManager,
            JwtService jwtService,
            @org.springframework.beans.factory.annotation.Value("${app.security.jwt.expiration}") Duration tokenExpiration) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
        this.tokenExpiration = tokenExpiration;
    }

    @Transactional
    public TokenResponse registerCustomer(RegisterRequest request) {
        String email = normalizeEmail(request.email());
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new EmailAlreadyRegisteredException();
        }

        AppUser user = userRepository.saveAndFlush(
                new AppUser(email, passwordEncoder.encode(request.password()), UserRole.CUSTOMER));
        return createTokenResponse(new AuthenticatedUser(user));
    }

    @Transactional(readOnly = true)
    public TokenResponse login(LoginRequest request) {
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(normalizeEmail(request.email()), request.password()));
        AuthenticatedUser user = (AuthenticatedUser) authentication.getPrincipal();
        return createTokenResponse(user);
    }

    private TokenResponse createTokenResponse(AuthenticatedUser user) {
        return new TokenResponse(
                jwtService.issueToken(user),
                "Bearer",
                Instant.now().plus(tokenExpiration),
                user.id(),
                user.email(),
                user.role());
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}