package com.tomato.live.support.api;

public record SupportAskResponse(
        String answer,
        SupportAnswerMode mode,
        SupportOrderData order,
        DelayClassification delay) {
}