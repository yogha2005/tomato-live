package com.tomato.live.dispatch.messaging;

import com.tomato.live.dispatch.application.DispatchOrchestrator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OrderReadyListenerTest {

    @Mock
    private DispatchOrchestrator dispatchOrchestrator;

    @Test
    void delegatesRabbitReadyMessageToAsyncOrchestrator() {
        OrderReadyEvent event = new OrderReadyEvent(UUID.randomUUID(), UUID.randomUUID());
        new OrderReadyListener(dispatchOrchestrator).onOrderReady(event);
        verify(dispatchOrchestrator).onOrderReady(event);
    }
}