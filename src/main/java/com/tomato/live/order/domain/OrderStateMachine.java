package com.tomato.live.order.domain;

import com.tomato.live.identity.domain.UserRole;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

@Component
public class OrderStateMachine {

    private static final Map<OrderStatus, OrderStatus> NEXT_STATUS = Map.of(
            OrderStatus.PLACED, OrderStatus.ACCEPTED,
            OrderStatus.ACCEPTED, OrderStatus.READY,
            OrderStatus.READY, OrderStatus.PICKED_UP,
            OrderStatus.PICKED_UP, OrderStatus.DELIVERED);

    public boolean mayRequest(UserRole role, OrderStatus requested,
                              boolean customerOwner, boolean restaurantOwner, boolean assignedRider) {
        if (role == UserRole.ADMIN) {
            return true;
        }
        return switch (role) {
            case CUSTOMER -> customerOwner && requested == OrderStatus.CANCELLED;
            case RESTAURANT -> restaurantOwner && EnumSet.of(
                    OrderStatus.ACCEPTED, OrderStatus.READY, OrderStatus.CANCELLED).contains(requested);
            case RIDER -> assignedRider && EnumSet.of(
                    OrderStatus.PICKED_UP, OrderStatus.DELIVERED).contains(requested);
            case ADMIN -> true;
        };
    }

    public boolean mayView(UserRole role, boolean customerOwner,
                           boolean restaurantOwner, boolean assignedRider) {
        return role == UserRole.ADMIN || customerOwner || restaurantOwner || assignedRider;
    }

    public void validateTransition(OrderStatus current, OrderStatus requested,
                                   UserRole role, boolean customerOwner,
                                   boolean restaurantOwner, boolean assignedRider) {
        if (!mayRequest(role, requested, customerOwner, restaurantOwner, assignedRider)) {
            throw new OrderAccessDeniedException();
        }

        if (requested == OrderStatus.CANCELLED) {
            boolean customerCanCancel = role == UserRole.CUSTOMER && customerOwner
                    && current == OrderStatus.PLACED;
            boolean restaurantCanCancel = role == UserRole.RESTAURANT && restaurantOwner
                    && Set.of(OrderStatus.ACCEPTED, OrderStatus.READY).contains(current);
            boolean adminCanCancel = role == UserRole.ADMIN
                    && !Set.of(OrderStatus.DELIVERED, OrderStatus.CANCELLED).contains(current);
            if (customerCanCancel || restaurantCanCancel || adminCanCancel) {
                return;
            }
            throw new InvalidOrderTransitionException(current, requested);
        }

        if (NEXT_STATUS.get(current) != requested) {
            throw new InvalidOrderTransitionException(current, requested);
        }
        boolean authorizedActor = role == UserRole.ADMIN
                || (requested == OrderStatus.ACCEPTED || requested == OrderStatus.READY)
                && role == UserRole.RESTAURANT && restaurantOwner
                || (requested == OrderStatus.PICKED_UP || requested == OrderStatus.DELIVERED)
                && role == UserRole.RIDER && assignedRider;
        if (!authorizedActor) {
            throw new OrderAccessDeniedException();
        }
    }
}