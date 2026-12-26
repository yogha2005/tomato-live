package com.tomato.live.support.application;

import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.support.api.DelayClassification;
import com.tomato.live.support.api.SupportAnswerMode;
import com.tomato.live.support.api.SupportAskRequest;
import com.tomato.live.support.api.SupportAskResponse;
import com.tomato.live.support.api.SupportOrderData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
public class SupportAnswerService {

    private static final Logger LOGGER = LoggerFactory.getLogger(SupportAnswerService.class);

    private final SupportDataService supportDataService;
    private final DelayClassifier delayClassifier;
    private final RuleBasedSupportResponder fallbackResponder;
    private final List<SupportAnswerGenerator> providers;

    public SupportAnswerService(SupportDataService supportDataService,
                                DelayClassifier delayClassifier,
                                RuleBasedSupportResponder fallbackResponder,
                                List<SupportAnswerGenerator> providers) {
        this.supportDataService = supportDataService;
        this.delayClassifier = delayClassifier;
        this.fallbackResponder = fallbackResponder;
        this.providers = List.copyOf(providers);
    }

    public SupportAskResponse ask(SupportAskRequest request, UUID requesterId, UserRole role) {
        SupportOrderData data = supportDataService.retrieve(request.orderId(), requesterId, role);
        DelayClassification delay = delayClassifier.classify(data).orElse(null);
        if (!providers.isEmpty()) {
            for (SupportAnswerGenerator provider : providers) {
                try {
                    String answer = provider.generate(request.question(), data, delay);
                    if (answer != null && !answer.isBlank()) {
                        return new SupportAskResponse(answer, SupportAnswerMode.AI_PROVIDER, data, delay);
                    }
                } catch (Exception exception) {
                    // Do not log the question, response, or provider exception; these may contain customer data/secrets.
                    LOGGER.warn("Optional support answer provider failed; using verified rule-based response");
                }
            }
            return new SupportAskResponse(fallbackResponder.answer(request.question(), data, delay),
                    SupportAnswerMode.RULE_BASED_FALLBACK, data, delay);
        }
        return new SupportAskResponse(fallbackResponder.answer(request.question(), data, delay),
                SupportAnswerMode.RULE_BASED, data, delay);
    }
}