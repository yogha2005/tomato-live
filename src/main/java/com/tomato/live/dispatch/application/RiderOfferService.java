package com.tomato.live.dispatch.application;

import com.tomato.live.dispatch.domain.DispatchJob;
import com.tomato.live.dispatch.domain.DispatchJobStatus;
import com.tomato.live.dispatch.domain.RiderOffer;
import com.tomato.live.dispatch.domain.RiderOfferStatus;
import com.tomato.live.dispatch.persistence.DispatchJobRepository;
import com.tomato.live.dispatch.persistence.RiderOfferRepository;
import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.order.domain.CustomerOrder;
import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.order.persistence.OrderRepository;
import com.tomato.live.rider.api.RiderOfferAcceptedResponse;
import com.tomato.live.rider.api.RiderOfferSummary;
import com.tomato.live.rider.api.RiderOffersResponse;
import com.tomato.live.rider.domain.RiderProfile;
import com.tomato.live.rider.persistence.RiderProfileRepository;
import com.tomato.live.tracking.api.TrackingEventType;
import com.tomato.live.tracking.application.TrackingEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class RiderOfferService {

    public static final Duration OFFER_LIFETIME = Duration.ofSeconds(30);
    private static final List<OrderStatus> ACTIVE_ORDER_STATUSES = List.of(
            OrderStatus.ACCEPTED, OrderStatus.READY, OrderStatus.PICKED_UP);

    private final OrderRepository orderRepository;
    private final DispatchJobRepository dispatchJobRepository;
    private final RiderOfferRepository riderOfferRepository;
    private final RiderProfileRepository riderProfileRepository;
    private final Clock clock;
    private final TrackingEventPublisher trackingEventPublisher;

    public RiderOfferService(
            OrderRepository orderRepository,
            DispatchJobRepository dispatchJobRepository,
            RiderOfferRepository riderOfferRepository,
            RiderProfileRepository riderProfileRepository,
            Clock clock,
            TrackingEventPublisher trackingEventPublisher) {
        this.orderRepository = orderRepository;
        this.dispatchJobRepository = dispatchJobRepository;
        this.riderOfferRepository = riderOfferRepository;
        this.riderProfileRepository = riderProfileRepository;
        this.clock = clock;
        this.trackingEventPublisher = trackingEventPublisher;
    }

    @Transactional(readOnly = true)
    public RiderOffersResponse getOffers(UUID targetRiderId, UUID requesterId, UserRole requesterRole) {
        verifyOfferReadAccess(targetRiderId, requesterId, requesterRole);
        Instant now = clock.instant();
        List<RiderOfferSummary> offers = riderOfferRepository
                .findByRiderIdAndStatusAndExpiresAtAfterOrderByCreatedAtAsc(
                        targetRiderId, RiderOfferStatus.PENDING, now)
                .stream()
                .map(offer -> new RiderOfferSummary(offer.getId(), offer.getOrderId()))
                .toList();
        return new RiderOffersResponse(offers);
    }

    @Transactional
    public OfferCreationResult createOffer(UUID orderId, UUID riderId, double distanceMeters) {
        CustomerOrder order = orderRepository.findByIdForUpdate(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.READY) {
            return OfferCreationResult.ALREADY_HANDLED;
        }
        DispatchJob job = dispatchJobRepository.findByOrderIdForUpdate(orderId).orElse(null);
        if (job == null || (job.getStatus() != DispatchJobStatus.QUEUED
                && job.getStatus() != DispatchJobStatus.SEARCHING)) {
            return OfferCreationResult.ALREADY_HANDLED;
        }
        if (job.getActiveOfferId() != null) {
            RiderOffer currentOffer = riderOfferRepository.findByIdForUpdate(job.getActiveOfferId()).orElse(null);
            if (currentOffer != null && currentOffer.getStatus() == RiderOfferStatus.PENDING
                    && currentOffer.getExpiresAt().isAfter(clock.instant())) {
                return OfferCreationResult.ALREADY_HANDLED;
            }
            if (currentOffer != null && currentOffer.getStatus() == RiderOfferStatus.PENDING) {
                currentOffer.expire(clock.instant());
            }
            job.offerExpired();
        }
        if (riderOfferRepository.existsByOrderIdAndRiderId(orderId, riderId)) {
            return OfferCreationResult.NOT_ELIGIBLE;
        }

        RiderProfile profile = riderProfileRepository.findByRiderIdForUpdate(riderId).orElse(null);
        Instant now = clock.instant();
        if (profile == null || !profile.isAcceptingOrders() || !profile.isOnline(now)) {
            return OfferCreationResult.NOT_ELIGIBLE;
        }
        long activeOrders = orderRepository.countByAssignedRiderIdAndStatusIn(riderId, ACTIVE_ORDER_STATUSES);
        long pendingReservations = riderOfferRepository.countByRiderIdAndStatusAndExpiresAtAfter(
                riderId, RiderOfferStatus.PENDING, now);
        if (activeOrders + pendingReservations >= profile.getCapacity()) {
            return OfferCreationResult.NOT_ELIGIBLE;
        }

        int attemptNumber = Math.toIntExact(riderOfferRepository.countByOrderId(orderId) + 1);
        RiderOffer offer = riderOfferRepository.saveAndFlush(new RiderOffer(orderId, riderId, attemptNumber,
                distanceMeters, now, now.plus(OFFER_LIFETIME)));
        job.offerCreated(offer.getId());
        return OfferCreationResult.CREATED;
    }

    @Transactional
    public RiderOfferAcceptedResponse acceptOffer(UUID offerId, UUID requesterId, UserRole requesterRole) {
        if (requesterRole != UserRole.RIDER) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Only the intended rider can accept an offer");
        }
        RiderOffer identifiedOffer = riderOfferRepository.findById(offerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rider offer was not found"));
        UUID orderId = identifiedOffer.getOrderId();
        CustomerOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order was not found"));
        DispatchJob job = dispatchJobRepository.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Dispatch is not active for this order"));
        RiderOffer offer = riderOfferRepository.findByIdForUpdate(offerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Rider offer was not found"));

        if (!offer.getRiderId().equals(requesterId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "This offer belongs to another rider");
        }
        if (offer.getStatus() != RiderOfferStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Offer has already been accepted, expired, or cancelled");
        }
        Instant now = clock.instant();
        if (!offer.getExpiresAt().isAfter(now)) {
            throw new ResponseStatusException(HttpStatus.GONE, "Rider offer has expired");
        }
        if (!offer.getId().equals(job.getActiveOfferId()) || job.getStatus() != DispatchJobStatus.OFFERED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Offer is no longer active for this order");
        }
        if (order.getStatus() != OrderStatus.READY || order.getAssignedRiderId() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Order is no longer available for assignment");
        }

        RiderProfile profile = riderProfileRepository.findByRiderIdForUpdate(requesterId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN,
                        "Rider profile is not available"));
        if (!profile.isAcceptingOrders() || !profile.isOnline(now)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Rider is no longer online and available to accept this order");
        }

        long activeOrders = orderRepository.countByAssignedRiderIdAndStatusIn(requesterId, ACTIVE_ORDER_STATUSES);
        long otherReservations = riderOfferRepository.countOtherLiveReservations(requesterId,
                RiderOfferStatus.PENDING, now, offerId);
        if (activeOrders + otherReservations >= profile.getCapacity()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Rider capacity is full");
        }

        // READY remains the order workflow state; assignment and dispatch-job state are committed atomically.
        order.assignRider(requesterId);
        offer.accept(now);
        job.assigned();
        orderRepository.flush();
        riderOfferRepository.flush();
        dispatchJobRepository.flush();
        trackingEventPublisher.orderChanged(orderId, TrackingEventType.RIDER_ASSIGNED);
        return new RiderOfferAcceptedResponse(offer.getId(), order.getId(), requesterId, order.getStatus());
    }

    @Transactional
    public boolean expireOfferIfDue(UUID offerId, Instant now) {
        RiderOffer discovered = riderOfferRepository.findById(offerId).orElse(null);
        if (discovered == null) {
            return false;
        }
        UUID orderId = discovered.getOrderId();
        orderRepository.findByIdForUpdate(orderId).orElse(null);
        DispatchJob job = dispatchJobRepository.findByOrderIdForUpdate(orderId).orElse(null);
        RiderOffer offer = riderOfferRepository.findByIdForUpdate(offerId).orElse(null);
        if (job == null || offer == null || offer.getStatus() != RiderOfferStatus.PENDING
                || offer.getExpiresAt().isAfter(now)) {
            return false;
        }
        offer.expire(now);
        if (offer.getId().equals(job.getActiveOfferId())) {
            job.offerExpired();
        }
        return true;
    }

    @Transactional
    public void markExhausted(UUID orderId, String reason) {
        dispatchJobRepository.findByOrderIdForUpdate(orderId).ifPresent(job -> {
            if (job.getActiveOfferId() == null
                    && (job.getStatus() == DispatchJobStatus.SEARCHING
                    || job.getStatus() == DispatchJobStatus.QUEUED)) {
                job.exhaust(reason);
            }
        });
    }

    private void verifyOfferReadAccess(UUID targetRiderId, UUID requesterId, UserRole requesterRole) {
        if (requesterRole != UserRole.ADMIN
                && (requesterRole != UserRole.RIDER || !targetRiderId.equals(requesterId))) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Riders may view only their own offers");
        }
    }
}