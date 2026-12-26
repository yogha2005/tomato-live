package com.tomato.live.support.application;

import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.support.api.SupportAnswerMode;
import com.tomato.live.support.api.SupportAskRequest;
import com.tomato.live.support.api.SupportEvent;
import com.tomato.live.support.api.SupportOrderData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SupportAnswerServiceTest {

    @Mock
    private SupportDataService supportDataService;
    @Mock
    private SupportAnswerGenerator provider;

    private final DelayClassifier delayClassifier = new DelayClassifier(
            java.time.Duration.ofMinutes(15), java.time.Duration.ofMinutes(30),
            java.time.Duration.ofMinutes(10), java.time.Duration.ofMinutes(10),
            java.time.Duration.ofMinutes(45), java.time.Clock.systemUTC());
    private final RuleBasedSupportResponder fallback = new RuleBasedSupportResponder();

    @Test
    void noProviderUsesGroundedRuleBasedFallback() {
        UUID orderId = UUID.randomUUID();
        SupportOrderData data = data(orderId);
        UUID customerId = UUID.randomUUID();
        when(supportDataService.retrieve(orderId, customerId, UserRole.CUSTOMER)).thenReturn(data);
        SupportAnswerService service = new SupportAnswerService(supportDataService,
                delayClassifier, fallback, List.of());

        var response = service.ask(new SupportAskRequest(orderId, "What is my current order status?"),
                customerId, UserRole.CUSTOMER);

        assertEquals(SupportAnswerMode.RULE_BASED, response.mode());
        assertTrue(response.answer().contains("READY"));
        assertEquals(data, response.order());
    }

    @Test
    void providerFailureDoesNotLeakProviderDetailsAndUsesRuleBasedAnswer() throws Exception {
        UUID orderId = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        SupportOrderData data = data(orderId);
        when(supportDataService.retrieve(orderId, customerId, UserRole.CUSTOMER)).thenReturn(data);
        when(provider.generate("What is my current order status?", data, null))
                .thenThrow(new IllegalStateException("secret provider token"));
        SupportAnswerService service = new SupportAnswerService(supportDataService,
                delayClassifier, fallback, List.of(provider));

        var response = service.ask(new SupportAskRequest(orderId, "What is my current order status?"),
                customerId, UserRole.CUSTOMER);

        assertEquals(SupportAnswerMode.RULE_BASED_FALLBACK, response.mode());
        assertTrue(response.answer().contains("READY"));
        assertTrue(!response.answer().contains("secret provider token"));
        verify(provider).generate("What is my current order status?", data, null);
    }

    private SupportOrderData data(UUID orderId) {
        return new SupportOrderData(orderId, OrderStatus.READY, Instant.now(), UUID.randomUUID(), null,
                new BigDecimal("12.00"), null, null, null, null,
                List.of(new SupportEvent("ORDER_STATUS", "READY", Instant.now())));
    }
}