package com.tomato.live.support.api;

import com.tomato.live.identity.application.AuthenticatedUser;
import com.tomato.live.support.application.SupportAnswerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/support")
@Tag(name = "Customer Support")
public class SupportController {

    private final SupportAnswerService supportAnswerService;

    public SupportController(SupportAnswerService supportAnswerService) {
        this.supportAnswerService = supportAnswerService;
    }

    @PostMapping("/ask")
    @PreAuthorize("hasAnyRole('CUSTOMER', 'ADMIN')")
    @Operation(summary = "Ask support about an order",
            description = "Answers from persisted order/payment/status/rider data. No external LLM provider is configured; the default answer mode is RULE_BASED.")
    public SupportAskResponse ask(@Valid @RequestBody SupportAskRequest request,
                                  @AuthenticationPrincipal AuthenticatedUser user) {
        return supportAnswerService.ask(request, user.id(), user.role());
    }
}