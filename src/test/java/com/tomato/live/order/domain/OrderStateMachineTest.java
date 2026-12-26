package com.tomato.live.order.domain;

import com.tomato.live.identity.domain.UserRole;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OrderStateMachineTest {

    private final OrderStateMachine stateMachine = new OrderStateMachine();

    @Test
    void restaurantCanAcceptAndPrepareItsOwnOrder() {
        assertDoesNotThrow(() -> stateMachine.validateTransition(
                OrderStatus.PLACED, OrderStatus.ACCEPTED, UserRole.RESTAURANT,
                false, true, false));
        assertDoesNotThrow(() -> stateMachine.validateTransition(
                OrderStatus.ACCEPTED, OrderStatus.READY, UserRole.RESTAURANT,
                false, true, false));
    }

    @Test
    void transitionCannotSkipARequiredStatus() {
        assertThrows(InvalidOrderTransitionException.class, () -> stateMachine.validateTransition(
                OrderStatus.PLACED, OrderStatus.READY, UserRole.ADMIN,
                false, false, false));
    }

    @Test
    void customerCanCancelOnlyTheirPlacedOrder() {
        assertDoesNotThrow(() -> stateMachine.validateTransition(
                OrderStatus.PLACED, OrderStatus.CANCELLED, UserRole.CUSTOMER,
                true, false, false));
        assertThrows(InvalidOrderTransitionException.class, () -> stateMachine.validateTransition(
                OrderStatus.ACCEPTED, OrderStatus.CANCELLED, UserRole.CUSTOMER,
                true, false, false));
    }

    @Test
    void unrelatedRoleCannotChangeOrderStatus() {
        assertThrows(OrderAccessDeniedException.class, () -> stateMachine.validateTransition(
                OrderStatus.PLACED, OrderStatus.ACCEPTED, UserRole.CUSTOMER,
                true, false, false));
    }
}