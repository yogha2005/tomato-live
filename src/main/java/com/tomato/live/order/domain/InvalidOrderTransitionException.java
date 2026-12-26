package com.tomato.live.order.domain;

public class InvalidOrderTransitionException extends RuntimeException {

    public InvalidOrderTransitionException(OrderStatus current, OrderStatus requested) {
        super("Order cannot transition from " + current + " to " + requested);
    }
}