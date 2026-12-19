
package com.warehouse.order.controller;

import com.warehouse.order.dto.CreateOrderRequest;
import com.warehouse.order.dto.OrderResponse;
import com.warehouse.order.entity.Order;
import com.warehouse.order.entity.OrderItem;
import com.warehouse.order.service.OrderService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import com.warehouse.order.dto.OrderItemResponse;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderResponse createOrder(
            @Valid @RequestBody CreateOrderRequest request
    ) {
        Order order = orderService.createOrder(request);
        return toResponse(order);
    }

    private OrderResponse toResponse(Order order) {
        List<OrderItemResponse> items = order.getItems()
                .stream()
                .map(this::toItemResponse)
                .toList();

        return new OrderResponse(
                order.getId(),
                order.getStatus(),
                order.getTotalAmount(),
                order.getCreatedAt(),
                items
        );
    }

    private OrderItemResponse toItemResponse(OrderItem item) {
        return new OrderItemResponse(
                item.getId(),
                item.getProduct().getId(),
                item.getProduct().getName(),
                item.getWarehouse().getId(),
                item.getWarehouse().getName(),
                item.getQuantity(),
                item.getUnitPrice(),
                item.getUnitPrice()
                        .multiply(java.math.BigDecimal.valueOf(item.getQuantity()))
        );
    }

    private OrderResponse mapToOrderResponse(Order order) {
        List<OrderItemResponse> items = order.getItems().stream()
                .map(item -> new OrderItemResponse(
                        item.getId(),
                        item.getProduct().getId(),
                        item.getProduct().getName(),
                        item.getWarehouse().getId(),
                        item.getWarehouse().getName(),
                        item.getQuantity(),
                        item.getUnitPrice(),
                        item.getUnitPrice().multiply(
                                BigDecimal.valueOf(item.getQuantity())
                        )
                ))
                .toList();

        return new OrderResponse(
                order.getId(),
                order.getStatus(),
                order.getTotalAmount(),
                order.getCreatedAt(),
                items
        );
    }

    @PostMapping("/{orderId}/cancel")
    public OrderResponse cancelOrder(@PathVariable Long orderId) {
        Order order = orderService.cancelOrder(orderId);

        return mapToOrderResponse(order);
    }

    @PostMapping("/{orderId}/fulfill")
    public OrderResponse fulfillOrder(@PathVariable Long orderId) {
        Order order = orderService.fulfillOrder(orderId);

        return mapToOrderResponse(order);
    }
}
