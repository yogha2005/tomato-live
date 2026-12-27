package com.tomato.live.dispatch.application;

import com.tomato.live.dispatch.domain.DispatchJob;
import com.tomato.live.dispatch.domain.DispatchOutboxEvent;
import com.tomato.live.dispatch.domain.DispatchJobStatus;
import com.tomato.live.dispatch.domain.RiderOfferStatus;
import com.tomato.live.dispatch.persistence.DispatchJobRepository;
import com.tomato.live.dispatch.persistence.DispatchOutboxRepository;
import com.tomato.live.dispatch.persistence.RiderOfferRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class DispatchOrderLifecycleService {

    private final DispatchJobRepository dispatchJobRepository;
    private final DispatchOutboxRepository outboxRepository;
    private final RiderOfferRepository riderOfferRepository;
    private final Clock clock;

    public DispatchOrderLifecycleService(
            DispatchJobRepository dispatchJobRepository,
            DispatchOutboxRepository outboxRepository,
            RiderOfferRepository riderOfferRepository,
            Clock clock) {
        this.dispatchJobRepository = dispatchJobRepository;
        this.outboxRepository = outboxRepository;
        this.riderOfferRepository = riderOfferRepository;
        this.clock = clock;
    }

    @Transactional
    public void queueOrderReady(UUID orderId) {
        if (dispatchJobRepository.existsById(orderId)) {
            return;
        }
        Instant now = clock.instant();
        dispatchJobRepository.saveAndFlush(new DispatchJob(orderId));
        outboxRepository.saveAndFlush(new DispatchOutboxEvent(orderId, now));
    }

    @Transactional
    public void cancelDispatch(UUID orderId) {
        dispatchJobRepository.findByOrderIdForUpdate(orderId).ifPresent(job -> {
            if (job.getActiveOfferId() != null) {
                riderOfferRepository.findByIdForUpdate(job.getActiveOfferId()).ifPresent(offer -> {
                    if (offer.getStatus() == RiderOfferStatus.PENDING) {
                        offer.cancel(clock.instant());
                    }
                });
            }
            job.cancel();
        });
    }

    @Transactional
    public boolean beginSearch(UUID orderId) {
        return dispatchJobRepository.findByOrderIdForUpdate(orderId)
                .filter(job -> {
                    if (job.getStatus() == DispatchJobStatus.QUEUED) {
                        job.beginSearch();
                        return true;
                    }
                    return job.getStatus() == DispatchJobStatus.SEARCHING
                            && job.getActiveOfferId() == null;
                })
                .isPresent();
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

    @Transactional
    public boolean retryExhausted(UUID orderId, String reason, Instant cutoff) {
        return dispatchJobRepository.findByOrderIdForUpdate(orderId)
                .filter(job -> job.getStatus() == DispatchJobStatus.EXHAUSTED
                        && reason.equals(job.getLastError())
                        && job.getUpdatedAt().isBefore(cutoff))
                .map(job -> {
                    job.beginSearch();
                    return true;
                }).orElse(false);
    }
}
