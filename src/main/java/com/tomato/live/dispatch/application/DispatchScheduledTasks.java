package com.tomato.live.dispatch.application;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DispatchScheduledTasks {

    private final DispatchOutboxPublisher outboxPublisher;
    private final DispatchOrchestrator dispatchOrchestrator;

    public DispatchScheduledTasks(DispatchOutboxPublisher outboxPublisher,
                                  DispatchOrchestrator dispatchOrchestrator) {
        this.outboxPublisher = outboxPublisher;
        this.dispatchOrchestrator = dispatchOrchestrator;
    }

    @Scheduled(fixedDelayString = "${app.dispatch.poll-interval-ms:1000}")
    public void publishOutboxEvents() {
        outboxPublisher.publishDueEvents();
    }

    @Scheduled(fixedDelayString = "${app.dispatch.poll-interval-ms:1000}")
    public void expireOffersAndResumeSearch() {
        dispatchOrchestrator.expireDueOffers();
    }
}