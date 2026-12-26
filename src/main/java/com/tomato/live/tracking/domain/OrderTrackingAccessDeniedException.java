package com.tomato.live.tracking.domain;

public class OrderTrackingAccessDeniedException extends RuntimeException {

    public OrderTrackingAccessDeniedException() {
        super("You do not have permission to track this order");
    }
}