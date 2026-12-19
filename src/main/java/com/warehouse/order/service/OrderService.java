package com.warehouse.order.service;

import com.warehouse.inventory.entity.InventoryMovement;
import com.warehouse.inventory.entity.InventoryMovementType;
import com.warehouse.inventory.repository.InventoryRepository;
import com.warehouse.inventory.repository.InventoryMovementRepository;
import com.warehouse.order.repository.OrderRepository;
import com.warehouse.product.repository.ProductRepository;
import com.warehouse.warehouse.repository.WarehouseRepository;
import org.springframework.stereotype.Service;
import com.warehouse.order.dto.CreateOrderRequest;
import com.warehouse.order.entity.Order;
import org.springframework.transaction.annotation.Transactional;
import com.warehouse.common.exception.ResourceNotFoundException;
import com.warehouse.product.entity.Product;
import com.warehouse.warehouse.entity.Warehouse;
import com.warehouse.order.dto.CreateOrderItemRequest;
import com.warehouse.order.entity.OrderItem;
import com.warehouse.inventory.entity.Inventory;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class OrderService {

    private final OrderRepository orderRepository;
    private final InventoryRepository inventoryRepository;
    private final InventoryMovementRepository inventoryMovementRepository;
    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;

    public OrderService(
            OrderRepository orderRepository,
            InventoryRepository inventoryRepository,
            InventoryMovementRepository inventoryMovementRepository,
            ProductRepository productRepository,
            WarehouseRepository warehouseRepository
    ) {
        this.orderRepository = orderRepository;
        this.inventoryRepository = inventoryRepository;
        this.inventoryMovementRepository = inventoryMovementRepository;
        this.productRepository = productRepository;
        this.warehouseRepository = warehouseRepository;
    }

    @Transactional
    public Order createOrder(CreateOrderRequest request) {
        validateNoDuplicateItems(request);

        Order order = new Order();

        List<CreateOrderItemRequest> sortedItems = request.items().stream()
                .sorted(
                        Comparator.comparing(CreateOrderItemRequest::productId)
                                .thenComparing(CreateOrderItemRequest::warehouseId)
                )
                .toList();

        for (CreateOrderItemRequest itemRequest : sortedItems) {

            Product product = getProduct(itemRequest.productId());
            Warehouse warehouse = getWarehouse(itemRequest.warehouseId());

            Inventory inventory = inventoryRepository
                    .findByProductIdAndWarehouseId(
                            itemRequest.productId(),
                            itemRequest.warehouseId()
                    )
                    .orElseThrow(() ->
                            new ResourceNotFoundException(
                                    "Inventory not found for product "
                                            + itemRequest.productId()
                                            + " in warehouse "
                                            + itemRequest.warehouseId()
                            )
                    );

            int updatedRows = inventoryRepository.reserveStock(
                    inventory.getId(),
                    itemRequest.quantity()
            );

            if (updatedRows == 0) {
                throw new IllegalArgumentException(
                        "Insufficient stock for product " + itemRequest.productId()
                                + " in warehouse " + itemRequest.warehouseId()
                );
            }

            Inventory updatedInventory = inventoryRepository
                    .findByProductIdAndWarehouseId(
                            itemRequest.productId(),
                            itemRequest.warehouseId()
                    )
                    .orElseThrow();

            InventoryMovement movement = new InventoryMovement(
                    updatedInventory,
                    InventoryMovementType.STOCK_RESERVED,
                    0,
                    itemRequest.quantity(),
                    "Order reservation"
            );

            inventoryMovementRepository.save(movement);

            OrderItem orderItem = new OrderItem(
                    product,
                    warehouse,
                    itemRequest.quantity(),
                    product.getPrice()
            );

            order.addItem(orderItem);
        }
        order.calculateTotalAmount();

        return orderRepository.save(order);
    }

    private Product getProduct(Long productId) {
        return productRepository.findById(productId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Product not found with id: " + productId
                        )
                );
    }

    private Warehouse getWarehouse(Long warehouseId) {
        return warehouseRepository.findById(warehouseId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Warehouse not found with id: " + warehouseId
                        )
                );
    }

    private void validateNoDuplicateItems(CreateOrderRequest request) {
        Set<String> uniqueItems = new HashSet<>();

        for (CreateOrderItemRequest item : request.items()) {
            String key = item.productId() + "-" + item.warehouseId();

            if (!uniqueItems.add(key)) {
                throw new IllegalArgumentException(
                        "Duplicate product and warehouse in order: " + key
                );
            }
        }
    }

    private Order getOrder(Long orderId) {
        return orderRepository.findById(orderId)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Order not found with id: " + orderId
                        )
                );
    }

    @Transactional
    public Order cancelOrder(Long orderId) {
        Order order = getOrder(orderId);

        // Only RESERVED orders can be canceled
        order.cancel();

        for (OrderItem item : order.getItems()) {
            Inventory inventory = inventoryRepository
                    .findByProductIdAndWarehouseId(
                            item.getProduct().getId(),
                            item.getWarehouse().getId()
                    )
                    .orElseThrow(() ->
                            new ResourceNotFoundException("Inventory not found")
                    );

            int updatedRows = inventoryRepository.releaseReservation(
                    inventory.getId(),
                    item.getQuantity()
            );

            if (updatedRows == 0) {
                throw new IllegalStateException(
                        "Could not release reservation for order " + orderId
                );
            }

            Inventory updatedInventory = inventoryRepository
                    .findByProductIdAndWarehouseId(
                            item.getProduct().getId(),
                            item.getWarehouse().getId()
                    )
                    .orElseThrow(() ->
                            new ResourceNotFoundException("Inventory not found")
                    );

            InventoryMovement movement = new InventoryMovement(
                    updatedInventory,
                    InventoryMovementType.RESERVATION_RELEASED,
                    0,
                    -item.getQuantity(),
                    "Order cancellation"
            );

            inventoryMovementRepository.save(movement);
        }

        return orderRepository.save(order);
    }

    @Transactional
    public Order fulfillOrder(Long orderId) {
        Order order = getOrder(orderId);

        // Only RESERVED orders can be fulfilled
        order.fulfill();

        List<OrderItem> items = order.getItems().stream()
                .sorted(Comparator.comparing(
                        (OrderItem item) -> item.getProduct().getId()
                ).thenComparing(item -> item.getWarehouse().getId()))
                .toList();

        for (OrderItem item : items) {
            Inventory inventory = inventoryRepository
                    .findByProductIdAndWarehouseId(
                            item.getProduct().getId(),
                            item.getWarehouse().getId()
                    )
                    .orElseThrow(() ->
                            new ResourceNotFoundException("Inventory not found")
                    );

            int updatedRows = inventoryRepository.dispatchStock(
                    inventory.getId(),
                    item.getQuantity()
            );

            if (updatedRows == 0) {
                throw new IllegalStateException(
                        "Could not dispatch stock for order " + orderId
                );
            }

            Inventory updatedInventory = inventoryRepository
                    .findByProductIdAndWarehouseId(
                            item.getProduct().getId(),
                            item.getWarehouse().getId()
                    )
                    .orElseThrow(() ->
                            new ResourceNotFoundException("Inventory not found")
                    );

            InventoryMovement movement = new InventoryMovement(
                    updatedInventory,
                    InventoryMovementType.STOCK_DISPATCHED,
                    -item.getQuantity(),
                    -item.getQuantity(),
                    "Order fulfillment"
            );

            inventoryMovementRepository.save(movement);
        }

        return orderRepository.save(order);
    }

}