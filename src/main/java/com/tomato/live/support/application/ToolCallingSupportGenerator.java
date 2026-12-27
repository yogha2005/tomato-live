package com.tomato.live.support.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.support.api.DelayClassification;
import com.tomato.live.support.api.SupportOrderData;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Component
@ConditionalOnProperty(name = "app.support.ai.enabled", havingValue = "true")
public class ToolCallingSupportGenerator implements SupportAnswerGenerator {
    private final ObjectMapper json;
    private final RuleBasedSupportResponder responder;
    private final String apiKey;
    private final String model;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();

    public ToolCallingSupportGenerator(ObjectMapper json, RuleBasedSupportResponder responder,
            @Value("${app.support.ai.api-key}") String apiKey,
            @Value("${app.support.ai.model:gpt-4.1-mini}") String model) {
        this.json = json;
        this.responder = responder;
        if (apiKey.isBlank()) throw new IllegalArgumentException("Support AI API key is required");
        this.apiKey = apiKey;
        this.model = model;
    }

    @Override
    public String generate(String question, SupportOrderData order, DelayClassification delay) throws Exception {
        // The model can choose a read-only tool. Order identity and data are bound server-side.
        List<Map<String, Object>> tools = List.of(
                tool("order_status", "Get the current order status or payment status"),
                tool("rider_location", "Get the last recorded rider location"),
                tool("delivery_eta", "Get the available estimated delivery time"),
                tool("delay_reason", "Get the evidence for a possible delay"));
        Map<String, Object> body = Map.of(
                "model", model, "input", question,
                "instructions", "Choose the read-only tool that best answers the question. Do not answer directly.",
                "tools", tools, "tool_choice", "required", "parallel_tool_calls", false, "store", false);
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.openai.com/v1/responses"))
                .timeout(Duration.ofSeconds(8))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IllegalStateException("Support provider unavailable");
        JsonNode output = json.readTree(response.body()).path("output");
        for (JsonNode item : output) {
            if (!"function_call".equals(item.path("type").asText())) continue;
            if (!json.readTree(item.path("arguments").asText()).isObject()
                    || !json.readTree(item.path("arguments").asText()).isEmpty()) {
                throw new IllegalStateException("Invalid support tool arguments");
            }
            String query = switch (item.path("name").asText()) {
                case "order_status" -> "What is the order status?";
                case "rider_location" -> "Where is the rider?";
                case "delivery_eta" -> "When is delivery expected?";
                case "delay_reason" -> "Why is the order late?";
                default -> throw new IllegalStateException("Unknown support tool");
            };
            // Render only verified application data. Model text is never returned to the customer.
            return responder.answer(query, order, delay);
        }
        throw new IllegalStateException("No support tool was selected");
    }

    private Map<String, Object> tool(String name, String description) {
        return Map.of("type", "function", "name", name, "description", description, "strict", true,
                "parameters", Map.of("type", "object", "properties", Map.of(),
                        "required", List.of(), "additionalProperties", false));
    }
}
