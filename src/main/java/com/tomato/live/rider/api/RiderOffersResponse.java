package com.tomato.live.rider.api;

import java.util.List;

public record RiderOffersResponse(List<RiderOfferSummary> offers) {
}