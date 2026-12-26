package com.tomato.live.rider.api;

import com.tomato.live.identity.application.AuthenticatedUser;
import com.tomato.live.identity.application.JwtService;
import com.tomato.live.identity.domain.AppUser;
import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.identity.persistence.UserRepository;
import com.tomato.live.rider.application.RiderLocationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;
import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RiderLocationApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JwtService jwtService;
    @MockBean
    private RiderLocationService riderLocationService;

    private AppUser rider;
    private AppUser otherRider;
    private AppUser admin;
    private String riderToken;
    private String adminToken;

    @BeforeEach
    void setUp() {
        rider = createUser(UserRole.RIDER);
        otherRider = createUser(UserRole.RIDER);
        admin = createUser(UserRole.ADMIN);
        riderToken = tokenFor(rider);
        adminToken = tokenFor(admin);
        when(riderLocationService.updateLocation(any(UUID.class), any(UUID.class), any(UserRole.class), any()))
                .thenAnswer(invocation -> {
                    UUID target = invocation.getArgument(0);
                    RiderLocationRequest request = invocation.getArgument(3);
                    return new RiderLocationResponse(target, request.lat(), request.lng(), Instant.now(), true);
                });
    }

    @Test
    void riderCanUpdateTheirOwnLocation() throws Exception {
        mockMvc.perform(post("/api/riders/{id}/location", rider.getId())
                        .header("Authorization", "Bearer " + riderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lat\":13.0827,\"lng\":80.2707}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riderId").value(rider.getId().toString()))
                .andExpect(jsonPath("$.lat").value(13.0827))
                .andExpect(jsonPath("$.lng").value(80.2707))
                .andExpect(jsonPath("$.online").value(true))
                .andExpect(jsonPath("$.lastLocationUpdate").isNotEmpty());

    }

    @Test
    void adminCanUpdateRiderLocation() throws Exception {
        mockMvc.perform(post("/api/riders/{id}/location", otherRider.getId())
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lat\":13.0827,\"lng\":80.2707}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riderId").value(otherRider.getId().toString()));
    }

    @Test
    void outOfRangeCoordinatesReturnValidationError() throws Exception {
        mockMvc.perform(post("/api/riders/{id}/location", rider.getId())
                        .header("Authorization", "Bearer " + riderToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lat\":91,\"lng\":181}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.lat").exists())
                .andExpect(jsonPath("$.fieldErrors.lng").exists());
    }

    @Test
    void unrelatedRoleCannotUpdateRiderLocation() throws Exception {
        AppUser customer = createUser(UserRole.CUSTOMER);
        mockMvc.perform(post("/api/riders/{id}/location", rider.getId())
                        .header("Authorization", "Bearer " + tokenFor(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lat\":13.0827,\"lng\":80.2707}"))
                .andExpect(status().isForbidden());
    }

    private AppUser createUser(UserRole role) {
        return userRepository.saveAndFlush(new AppUser(
                role.name().toLowerCase() + "-" + UUID.randomUUID() + "@example.com", "encoded-password", role));
    }

    private String tokenFor(AppUser user) {
        return jwtService.issueToken(new AuthenticatedUser(user));
    }
}