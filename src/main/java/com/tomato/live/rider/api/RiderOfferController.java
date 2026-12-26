package com.tomato.live.rider.api;

import com.tomato.live.dispatch.application.RiderOfferService;
import com.tomato.live.identity.application.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/riders")
@Tag(name = "Riders")
public class RiderOfferController {

    private final RiderOfferService riderOfferService;

    public RiderOfferController(RiderOfferService riderOfferService) {
        this.riderOfferService = riderOfferService;
    }

    @GetMapping("/{id}/offers")
    @PreAuthorize("hasAnyRole('RIDER', 'ADMIN')")
    @Operation(summary = "List pending offers for a rider")
    public RiderOffersResponse getOffers(@PathVariable UUID id,
                                         @AuthenticationPrincipal AuthenticatedUser user) {
        return riderOfferService.getOffers(id, user.id(), user.role());
    }

    @PostMapping("/{id}/offers/{offerId}/accept")
    @PreAuthorize("hasRole('RIDER')")
    @Operation(summary = "Accept an active rider offer",
            description = "Only the rider named by the offer can accept it; pending offers expire after 30 seconds.")
    public RiderOfferAcceptedResponse acceptOffer(@PathVariable UUID id,
                                                  @PathVariable UUID offerId,
                                                  @AuthenticationPrincipal AuthenticatedUser user) {
        if (!id.equals(user.id())) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.FORBIDDEN,
                    "Riders may accept offers only for their own rider account");
        }
        return riderOfferService.acceptOffer(offerId, user.id(), user.role());
    }
}