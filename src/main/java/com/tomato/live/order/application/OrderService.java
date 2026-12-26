package com.tomato.live.order.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.dispatch.application.DispatchOrderLifecycleService;
import com.tomato.live.identity.domain.AppUser;
import com.tomato.live.identity.domain.UserRole;
import com.tomato.live.identity.persistence.UserRepository;
import com.tomato.live.order.api.CreateOrderItemRequest;
import com.tomato.live.order.api.CreateOrderRequest;
import com.tomato.live.order.api.OrderItemResponse;
import com.tomato.live.order.api.OrderResponse;
import com.tomato.live.order.domain.CustomerOrder;
import com.tomato.live.order.domain.InvalidOrderTransitionException;
import com.tomato.live.order.domain.OrderAccessDeniedException;
import com.tomato.live.order.domain.OrderIdempotencyKey;
import com.tomato.live.order.domain.OrderIdempotencyKeyId;
import com.tomato.live.order.domain.OrderItem;
import com.tomato.live.order.domain.OrderStateMachine;
import com.tomato.live.order.domain.OrderStatus;
import com.tomato.live.order.domain.OrderStatusEvent;
import com.tomato.live.order.persistence.OrderIdempotencyKeyRepository;
import com.tomato.live.order.persistence.OrderRepository;
import com.tomato.live.order.persistence.OrderStatusEventRepository;
import com.tomato.live.payment.domain.PaymentStatus;
import com.tomato.live.payment.persistence.PaymentRepository;
import com.tomato.live.restaurant.domain.MenuItem;
import com.tomato.live.restaurant.persistence.MenuItemRepository;
import com.tomato.live.tracking.api.TrackingEventType;
import com.tomato.live.tracking.application.TrackingEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.time.Clock;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final OrderIdempotencyKeyRepository idempotencyKeyRepository;
    private final UserRepository userRepository;
    private final MenuItemRepository menuItemRepository;
    private final OrderStateMachine stateMachine;
    private final ObjectMapper objectMapper;
    private final PaymentRepository paymentRepository;
    private final DispatchOrderLifecycleService dispatchOrderLifecycleService;
    private final TrackingEventPublisher trackingEventPublisher;
    private final OrderStatusEventRepository orderStatusEventRepository;
    private final Clock clock;

    public OrderService(
            OrderRepository orderRepository,
            OrderIdempotencyKeyRepository idempotencyKeyRepository,
            UserRepository userRepository,
            MenuItemRepository menuItemRepository,
            OrderStateMachine stateMachine,
            ObjectMapper objectMapper,
            PaymentRepository paymentRepository,
            DispatchOrderLifecycleService dispatchOrderLifecycleService,
            TrackingEventPublisher trackingEventPublisher,
            OrderStatusEventRepository orderStatusEventRepository,
            Clock clock) {
        this.orderRepository = orderRepository;
        this.idempotencyKeyRepository = idempotencyKeyRepository;
        this.userRepository = userRepository;
        this.menuItemRepository = menuItemRepository;
        this.stateMachine = stateMachine;
        this.objectMapper = objectMapper;
        this.paymentRepository = paymentRepository;
        this.dispatchOrderLifecycleService = dispatchOrderLifecycleService;
        this.trackingEventPublisher = trackingEventPublisher;
        this.orderStatusEventRepository = orderStatusEventRepository;
        this.clock = clock;
    }

    @Transactional
    public OrderResponse createOrder(UUID customerId, String idempotencyKey, CreateOrderRequest request) {
        AppUser customer = userRepository.findByIdForUpdate(customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED,
                        "Authenticated customer account was not found"));
        if (customer.getRole() != UserRole.CUSTOMER) {
            throw new OrderAccessDeniedException();
        }
        if ((request.deliveryLat() == null) != (request.deliveryLng() == null)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "deliveryLat and deliveryLng must be provided together");
        }

        String requestHash = hashRequest(request);
        OrderIdempotencyKeyId keyId = new OrderIdempotencyKeyId(customerId, idempotencyKey);
        var existingKey = idempotencyKeyRepository.findById(keyId);
        if (existingKey.isPresent()) {
            OrderIdempotencyKey storedKey = existingKey.get();
            if (!MessageDigest.isEqual(storedKey.getRequestHash().getBytes(), requestHash.getBytes())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Idempotency-Key was already used with a different request");
            }
            return toResponse(storedKey.getOrder());
        }

        AppUser restaurant = userRepository.findById(request.restaurantId())
                .filter(account -> account.getRole() == UserRole.RESTAURANT)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Restaurant was not found"));

        List<UUID> menuItemIds = request.items().stream().map(CreateOrderItemRequest::menuItemId).distinct().toList();
        List<MenuItem> menuItems = menuItemRepository.findAllByRestaurantIdAndIdInAndAvailableTrue(
                restaurant.getId(), menuItemIds);
        Map<UUID, MenuItem> menuItemsById = new HashMap<>();
        menuItems.forEach(item -> menuItemsById.put(item.getId(), item));
        if (menuItemsById.size() != menuItemIds.size()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "One or more menu items are unavailable for this restaurant");
        }

        BigDecimal total = BigDecimal.ZERO;
        for (CreateOrderItemRequest itemRequest : request.items()) {
            MenuItem menuItem = menuItemsById.get(itemRequest.menuItemId());
            total = total.add(menuItem.getPrice().multiply(BigDecimal.valueOf(itemRequest.quantity())));
        }

        CustomerOrder order = new CustomerOrder(customerId, restaurant.getId(), total,
            request.deliveryLat(), request.deliveryLng());
        for (int line = 0; line < request.items().size(); line++) {
            CreateOrderItemRequest itemRequest = request.items().get(line);
            MenuItem menuItem = menuItemsById.get(itemRequest.menuItemId());
            order.addItem(new OrderItem(menuItem.getId(), line, menuItem.getName(),
                    menuItem.getPrice(), itemRequest.quantity()));
        }
        CustomerOrder savedOrder = orderRepository.saveAndFlush(order);
        orderStatusEventRepository.save(new OrderStatusEvent(savedOrder.getId(), OrderStatus.PLACED,
            customerId, clock.instant()));
        idempotencyKeyRepository.save(new OrderIdempotencyKey(
                customerId, idempotencyKey, requestHash, savedOrder));
        idempotencyKeyRepository.flush();
        return toResponse(savedOrder);
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(UUID orderId, UUID requesterId, UserRole requesterRole) {
        CustomerOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order was not found"));
        verifyViewPermission(order, requesterId, requesterRole);
        return toResponse(order);
    }

    @Transactional
    public OrderResponse updateStatus(UUID orderId, UUID requesterId, UserRole requesterRole,
                                      OrderStatus requestedStatus) {
        CustomerOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order was not found"));
        boolean customerOwner = order.getCustomerId().equals(requesterId);
        boolean restaurantOwner = order.getRestaurantId().equals(requesterId);
        boolean assignedRider = requesterId.equals(order.getAssignedRiderId());
        try {
            stateMachine.validateTransition(order.getStatus(), requestedStatus, requesterRole,
                    customerOwner, restaurantOwner, assignedRider);
        } catch (OrderAccessDeniedException exception) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, exception.getMessage());
        } catch (InvalidOrderTransitionException exception) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, exception.getMessage());
        }
        if (requestedStatus == OrderStatus.ACCEPTED
                && !paymentRepository.existsByOrderIdAndStatus(orderId, PaymentStatus.SUCCEEDED)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Order cannot be accepted before successful payment");
        }
        order.changeStatus(requestedStatus);
        orderStatusEventRepository.saveAndFlush(new OrderStatusEvent(orderId, requestedStatus,
            requesterId, clock.instant()));
        if (requestedStatus == OrderStatus.READY) {
            dispatchOrderLifecycleService.queueOrderReady(orderId);
        } else if (requestedStatus == OrderStatus.CANCELLED) {
            dispatchOrderLifecycleService.cancelDispatch(orderId);
        }
        orderRepository.flush();
        trackingEventPublisher.orderChanged(orderId, TrackingEventType.STATUS);
        return toResponse(order);
    }

    private void verifyViewPermission(CustomerOrder order, UUID requesterId, UserRole requesterRole) {
        boolean customerOwner = order.getCustomerId().equals(requesterId);
        boolean restaurantOwner = order.getRestaurantId().equals(requesterId);
        boolean assignedRider = requesterId.equals(order.getAssignedRiderId());
        if (!stateMachine.mayView(requesterRole, customerOwner, restaurantOwner, assignedRider)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order was not found");
        }
    }

    private String hashRequest(CreateOrderRequest request) {
        try {
            byte[] canonicalRequest = objectMapper.writeValueAsBytes(request);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonicalRequest));
        } catch (JsonProcessingException | NoSuchAlgorithmException exception) {
            throw new IllegalStateException("Could not compute the order request fingerprint", exception);
        }
    }

    private OrderResponse toResponse(CustomerOrder order) {
        List<OrderItemResponse> items = order.getItems().stream()
                .map(item -> new OrderItemResponse(item.getMenuItemId(), item.getItemName(), item.getQuantity(),
                        item.getUnitPrice(), item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity()))))
                .toList();
        return new OrderResponse(order.getId(), order.getStatus(), order.getTotal(),
                order.getRestaurantId(), order.getCreatedAt(), items);
    }
}