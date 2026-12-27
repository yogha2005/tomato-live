package com.tomato.live.evaluation.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.identity.persistence.UserRepository;
import com.tomato.live.rider.application.RiderLocationService;
import com.tomato.live.rider.persistence.RiderProfileRepository;
import com.tomato.live.restaurant.persistence.MenuItemRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "app.evaluation.enabled=true")
class EvalActorsApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;
        @Autowired
        private ObjectMapper objectMapper;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RiderProfileRepository riderProfileRepository;
    @Autowired
    private MenuItemRepository menuItemRepository;
    @MockBean
    private RiderLocationService riderLocationService;

    @Test
    void createsPersistedActorsAndReturnsExactEvaluationContract() throws Exception {
        long before = userRepository.count();
                long ridersBefore = riderProfileRepository.count();
        java.util.Set<java.util.UUID> existingRiderIds = riderProfileRepository.findAll().stream()
                .map(profile -> profile.getRiderId()).collect(java.util.stream.Collectors.toSet());

        String response = mockMvc.perform(post("/api/eval/actors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"riders\":2,\"restaurants\":1,\"customers\":2,"
                                + "\"near\":{\"lat\":13.0827,\"lng\":80.2707},\"rider_capacity\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riders.length()").value(2))
                .andExpect(jsonPath("$.riders[0].id").isNotEmpty())
                .andExpect(jsonPath("$.riders[0].token").isNotEmpty())
                .andExpect(jsonPath("$.riders[0].capacity").value(2))
                .andExpect(jsonPath("$.restaurants.length()").value(1))
                .andExpect(jsonPath("$.restaurants[0].id").isNotEmpty())
                .andExpect(jsonPath("$.restaurants[0].token").isNotEmpty())
                .andExpect(jsonPath("$.restaurants[0].capacity").doesNotExist())
                .andExpect(jsonPath("$.customers.length()").value(2))
                .andExpect(jsonPath("$.customers[0].id").isNotEmpty())
                .andExpect(jsonPath("$.customers[0].token").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        assertEquals(before + 5, userRepository.count());
        assertEquals(ridersBefore + 2, riderProfileRepository.count());
        JsonNode responseBody = objectMapper.readTree(response);
        var restaurantId = java.util.UUID.fromString(responseBody.get("restaurants").get(0).get("id").asText());
        assertEquals(1, menuItemRepository.findAllByRestaurantIdAndAvailableTrueOrderByNameAsc(restaurantId).size());
        for (JsonNode actor : responseBody.get("riders")) {
            var profile = riderProfileRepository.findById(java.util.UUID.fromString(actor.get("id").asText()))
                    .orElseThrow();
            assertEquals(2, profile.getCapacity());
            assertTrue(!existingRiderIds.contains(profile.getRiderId()));
        }
        verify(riderLocationService, org.mockito.Mockito.times(2)).updateLocation(
                any(), any(), eq(UserRole.ADMIN), any());
    }

    @Test
    void invalidActorCountsAreRejected() throws Exception {
        mockMvc.perform(post("/api/eval/actors")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"riders\":201,\"restaurants\":1,\"customers\":1,"
                                + "\"near\":{\"lat\":13.0,\"lng\":80.0},\"rider_capacity\":2}"))
                .andExpect(status().isBadRequest());
    }
}
