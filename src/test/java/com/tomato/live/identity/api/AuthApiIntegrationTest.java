package com.tomato.live.identity.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void customerCanRegisterAndReceiveBearerToken() throws Exception {
        String request = objectMapper.writeValueAsString(new RegisterRequest(
                "customer-" + UUID.randomUUID() + "@example.com", "a-strong-password-123"));

        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
    }

    @Test
    void customerTokenCannotAccessAdminNamespace() throws Exception {
        String request = objectMapper.writeValueAsString(new RegisterRequest(
                "customer-" + UUID.randomUUID() + "@example.com", "a-strong-password-123"));
        String response = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode responseBody = objectMapper.readTree(response);
        String token = responseBody.get("accessToken").asText();

        mockMvc.perform(get("/api/v1/admin/health")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void invalidRegistrationReturnsStructuredValidationErrors() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\",\"password\":\"short\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.email").exists())
                .andExpect(jsonPath("$.fieldErrors.password").exists());
    }

        @Test
        void evaluationActorEndpointIsDeniedWhenEvaluationFlagIsDisabled() throws Exception {
                mockMvc.perform(post("/api/eval/actors")
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content("{\"riders\":1,\"restaurants\":1,\"customers\":1,"
                                                                + "\"near\":{\"lat\":13.0827,\"lng\":80.2707},\"rider_capacity\":2}"))
                                .andExpect(status().isUnauthorized());
        }
}