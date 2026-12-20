package com.warehouse.order.controller;

import com.warehouse.common.dto.PageResponse;
import com.warehouse.order.dto.CreateOrderRequest;
import com.warehouse.order.dto.OrderResponse;
import com.warehouse.order.entity.Order;
import com.warehouse.order.entity.OrderStatus;
import com.warehouse.order.mapper.OrderMapper;
import com.warehouse.order.service.OrderService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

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
            @Valid @RequestBody CreateOrderRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false)
            String idempotencyKey
    ) {
        Order order = orderService.createOrder(request, idempotencyKey);
        return OrderMapper.toResponse(order);
    }

    @GetMapping
    public PageResponse<OrderResponse> getOrders(
            @RequestParam(required = false) OrderStatus status,
            @PageableDefault(
                    size = 20,
                    sort = "createdAt",
                    direction = Sort.Direction.DESC
            ) Pageable pageable
    ) {
        return orderService.getOrders(status, pageable);
    }

    @GetMapping("/{orderId}")
    public OrderResponse getOrder(@PathVariable Long orderId) {
        return orderService.getOrderById(orderId);
    }

    @PostMapping("/{orderId}/cancel")
    public OrderResponse cancelOrder(@PathVariable Long orderId) {
        Order order = orderService.cancelOrder(orderId);
        return OrderMapper.toResponse(order);
    }

    @PostMapping("/{orderId}/fulfill")
    public OrderResponse fulfillOrder(@PathVariable Long orderId) {
        Order order = orderService.fulfillOrder(orderId);
        return OrderMapper.toResponse(order);
    }
}
