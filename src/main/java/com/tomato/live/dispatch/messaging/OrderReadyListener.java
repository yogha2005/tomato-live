package com.tomato.live.dispatch.messaging;

import com.tomato.live.config.RabbitConfiguration;
import com.tomato.live.dispatch.application.DispatchOrchestrator;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class OrderReadyListener {

    private final DispatchOrchestrator dispatchOrchestrator;

    public OrderReadyListener(DispatchOrchestrator dispatchOrchestrator) {
        this.dispatchOrchestrator = dispatchOrchestrator;
    }

    @RabbitListener(queues = RabbitConfiguration.DISPATCH_QUEUE)
    public void onOrderReady(OrderReadyEvent event) {
        dispatchOrchestrator.onOrderReady(event);
    }
}