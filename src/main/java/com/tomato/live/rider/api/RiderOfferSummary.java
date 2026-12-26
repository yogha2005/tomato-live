package com.tomato.live.rider.api;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

public record RiderOfferSummary(
        @JsonProperty("offer_id") UUID offerId,
        @JsonProperty("order_id") UUID orderId) {
}