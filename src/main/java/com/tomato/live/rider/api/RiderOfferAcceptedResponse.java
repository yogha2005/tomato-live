package com.tomato.live.rider.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomato.live.order.domain.OrderStatus;

import java.util.UUID;

public record RiderOfferAcceptedResponse(
        @JsonProperty("offer_id") UUID offerId,
        @JsonProperty("order_id") UUID orderId,
        @JsonProperty("assigned_rider_id") UUID assignedRiderId,
        OrderStatus status) {
}