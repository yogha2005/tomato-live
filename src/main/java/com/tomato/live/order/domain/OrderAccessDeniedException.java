package com.tomato.live.order.domain;

public class OrderAccessDeniedException extends RuntimeException {

    public OrderAccessDeniedException() {
        super("You do not have permission to access this order");
    }
}