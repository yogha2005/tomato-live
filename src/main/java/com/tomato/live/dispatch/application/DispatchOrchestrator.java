package com.tomato.live.dispatch.application;

import com.tomato.live.dispatch.domain.DispatchJob;
import com.tomato.live.dispatch.domain.DispatchJobStatus;
import com.tomato.live.dispatch.domain.RiderOffer;
import com.tomato.live.dispatch.domain.RiderOfferStatus;
import com.tomato.live.dispatch.messaging.OrderReadyEvent;
import com.tomato.live.dispatch.persistence.DispatchJobRepository;
import com.tomato.live.dispatch.persistence.RiderOfferRepository;
import com.tomato.live.order.domain.CustomerOrder;
import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.order.persistence.OrderRepository;
import com.tomato.live.rider.api.NearbyRiderResponse;
import com.tomato.live.rider.application.RiderAvailabilityService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class DispatchOrchestrator {

    private final DispatchJobRepository dispatchJobRepository;
    private final RiderOfferRepository riderOfferRepository;
    private final OrderRepository orderRepository;
    private final RiderAvailabilityService riderAvailabilityService;
    private final DispatchOrderLifecycleService lifecycleService;
    private final RiderOfferService riderOfferService;
    private final Clock clock;
    private final double searchRadiusMeters;

    public DispatchOrchestrator(
            DispatchJobRepository dispatchJobRepository,
            RiderOfferRepository riderOfferRepository,
            OrderRepository orderRepository,
            RiderAvailabilityService riderAvailabilityService,
            DispatchOrderLifecycleService lifecycleService,
            RiderOfferService riderOfferService,
            Clock clock,
            @Value("${app.dispatch.search-radius-meters:5000}") double searchRadiusMeters) {
        this.dispatchJobRepository = dispatchJobRepository;
        this.riderOfferRepository = riderOfferRepository;
        this.orderRepository = orderRepository;
        this.riderAvailabilityService = riderAvailabilityService;
        this.lifecycleService = lifecycleService;
        this.riderOfferService = riderOfferService;
        this.clock = clock;
        if (!Double.isFinite(searchRadiusMeters) || searchRadiusMeters <= 0) {
            throw new IllegalArgumentException("Dispatch search radius must be positive");
        }
        this.searchRadiusMeters = searchRadiusMeters;
    }

    public void onOrderReady(OrderReadyEvent event) {
        if (lifecycleService.beginSearch(event.orderId())) {
            dispatchNext(event.orderId());
        }
    }

    public void dispatchNext(UUID orderId) {
        DispatchJob job = dispatchJobRepository.findById(orderId).orElse(null);
        if (job == null || job.getStatus() == DispatchJobStatus.ASSIGNED
                || job.getStatus() == DispatchJobStatus.EXHAUSTED
                || job.getStatus() == DispatchJobStatus.CANCELLED) {
            return;
        }
        if (job.getActiveOfferId() != null) {
            RiderOffer activeOffer = riderOfferRepository.findById(job.getActiveOfferId()).orElse(null);
            if (activeOffer != null && activeOffer.getStatus() == RiderOfferStatus.PENDING
                    && activeOffer.getExpiresAt().isAfter(clock.instant())) {
                return;
            }
            if (activeOffer != null && activeOffer.getStatus() == RiderOfferStatus.PENDING) {
                riderOfferService.expireOfferIfDue(activeOffer.getId(), clock.instant());
            }
            job = dispatchJobRepository.findById(orderId).orElse(null);
            if (job == null || job.getActiveOfferId() != null
                    || job.getStatus() != DispatchJobStatus.SEARCHING) {
                return;
            }
        }
        if (job.getStatus() == DispatchJobStatus.QUEUED) {
            if (!lifecycleService.beginSearch(orderId)) {
                return;
            }
        } else if (job.getStatus() != DispatchJobStatus.SEARCHING) {
            return;
        }

        CustomerOrder order = orderRepository.findById(orderId).orElse(null);
        if (order == null || order.getStatus() != OrderStatus.READY) {
            lifecycleService.cancelDispatch(orderId);
            return;
        }
        if (order.getDeliveryLatitude() == null || order.getDeliveryLongitude() == null) {
            riderOfferService.markExhausted(orderId, "Order has no delivery coordinates for rider search");
            return;
        }

        List<NearbyRiderResponse> candidates = riderAvailabilityService.findAllNearbyAvailableRiders(
                order.getDeliveryLatitude().doubleValue(), order.getDeliveryLongitude().doubleValue(),
                searchRadiusMeters);
        Set<UUID> alreadyOffered = new HashSet<>(riderOfferRepository.findRiderIdsByOrderId(orderId));
        for (NearbyRiderResponse candidate : candidates) {
            if (alreadyOffered.contains(candidate.riderId())) {
                continue;
            }
            OfferCreationResult result = riderOfferService.createOffer(
                    orderId, candidate.riderId(), candidate.distanceMeters());
            if (result == OfferCreationResult.CREATED || result == OfferCreationResult.ALREADY_HANDLED) {
                return;
            }
        }
        riderOfferService.markExhausted(orderId, "No nearby online rider with remaining capacity");
    }

    public void reconcileSearchingJobs() {
        for (DispatchJob job : dispatchJobRepository.findTop100ByStatusAndActiveOfferIdIsNullOrderByUpdatedAtAsc(
                DispatchJobStatus.SEARCHING)) {
            dispatchNext(job.getOrderId());
        }
    }

    public void expireDueOffers() {
        var now = clock.instant();
        List<RiderOffer> expired = riderOfferRepository.findTop100ByStatusAndExpiresAtLessThanEqualOrderByExpiresAtAsc(
                RiderOfferStatus.PENDING, now);
        for (RiderOffer offer : expired) {
            riderOfferService.expireOfferIfDue(offer.getId(), now);
        }
        reconcileSearchingJobs();
    }
}