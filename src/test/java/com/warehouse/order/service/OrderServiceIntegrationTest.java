package com.warehouse.order.service;

import com.warehouse.common.dto.PageResponse;
import com.warehouse.common.exception.IdempotencyConflictException;
import com.warehouse.common.exception.ResourceNotFoundException;
import com.warehouse.inventory.entity.Inventory;
import com.warehouse.inventory.entity.InventoryMovement;
import com.warehouse.inventory.entity.InventoryMovementType;
import com.warehouse.inventory.repository.InventoryMovementRepository;
import com.warehouse.inventory.repository.InventoryRepository;
import com.warehouse.order.dto.CreateOrderItemRequest;
import com.warehouse.order.dto.CreateOrderRequest;
import com.warehouse.order.dto.OrderResponse;
import com.warehouse.order.entity.Order;
import com.warehouse.order.entity.OrderItem;
import com.warehouse.order.entity.OrderStatus;
import com.warehouse.order.repository.OrderItemRepository;
import com.warehouse.order.repository.OrderRepository;
import com.warehouse.product.entity.Product;
import com.warehouse.product.repository.ProductRepository;
import com.warehouse.warehouse.entity.Warehouse;
import com.warehouse.warehouse.repository.WarehouseRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Testcontainers
class OrderServiceIntegrationTest {

    @Autowired
    private OrderService orderService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OrderItemRepository orderItemRepository;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private InventoryMovementRepository inventoryMovementRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Container
    static PostgreSQLContainer postgres =
            new PostgreSQLContainer("postgres:17")
                    .withDatabaseName("warehouse_test")
                    .withUsername("test")
                    .withPassword("test");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @BeforeEach
    void cleanUpDatabase() {
        orderItemRepository.deleteAll();
        orderRepository.deleteAll();
        inventoryMovementRepository.deleteAll();
        inventoryRepository.deleteAll();
        productRepository.deleteAll();
        warehouseRepository.deleteAll();
    }

    private Product saveProduct(String sku, String name, String price) {
        return productRepository.saveAndFlush(new Product(
                sku,
                name,
                "Integration test product",
                new BigDecimal(price)
        ));
    }

    private Warehouse saveWarehouse(String name, String location) {
        return warehouseRepository.saveAndFlush(new Warehouse(name, location));
    }

    private Inventory saveInventory(
            Product product,
            Warehouse warehouse,
            int onHand
    ) {
        return inventoryRepository.saveAndFlush(
                new Inventory(product, warehouse, onHand)
        );
    }

    private CreateOrderRequest request(
            Long productId,
            Long warehouseId,
            int quantity
    ) {
        return new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(productId, warehouseId, quantity)
        ));
    }

    private InventoryMovement movementOfType(
            List<InventoryMovement> movements,
            InventoryMovementType type
    ) {
        return movements.stream()
                .filter(movement -> movement.getMovementType() == type)
                .findFirst()
                .orElseThrow();
    }

    @Test
    void createOrder_shouldPersistOrderItemsReserveStockAndSaveMovement() {
        // Arrange
        Product product = saveProduct("ORD-SKU-1", "Laptop", "100.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 10);

        CreateOrderRequest request = request(
                product.getId(),
                warehouse.getId(),
                3
        );

        // Act
        Order order = orderService.createOrder(request);

        // Assert
        assertNotNull(order.getId());
        assertEquals(OrderStatus.RESERVED, order.getStatus());
        assertEquals(0, new BigDecimal("300.00")
                .compareTo(order.getTotalAmount()));
        assertEquals(1, order.getItems().size());

        OrderItem item = order.getItems().getFirst();
        assertNotNull(item.getId());
        assertEquals(product.getId(), item.getProduct().getId());
        assertEquals(warehouse.getId(), item.getWarehouse().getId());
        assertEquals(3, item.getQuantity());
        assertEquals(0, new BigDecimal("100.00")
                .compareTo(item.getUnitPrice()));

        Order persistedOrder = orderRepository.findById(order.getId())
                .orElseThrow();
        assertEquals(OrderStatus.RESERVED, persistedOrder.getStatus());

        Inventory updatedInventory = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();
        assertEquals(10, updatedInventory.getOnHand());
        assertEquals(3, updatedInventory.getReserved());
        assertEquals(7, updatedInventory.getAvailable());

        List<InventoryMovement> movements = inventoryMovementRepository
                .findAllByInventoryIdOrderByCreatedAtDesc(inventory.getId());
        assertEquals(1, movements.size());

        InventoryMovement movement = movements.getFirst();
        assertEquals(
                InventoryMovementType.STOCK_RESERVED,
                movement.getMovementType()
        );
        assertEquals(0, movement.getOnHandChange());
        assertEquals(3, movement.getReservedChange());
        assertEquals("Order reservation", movement.getReason());
    }

    @Test
    void createOrder_shouldReserveStockForAllItemsAndCalculateTotal() {
        // Arrange
        Product productOne = saveProduct("ORD-SKU-2", "Mouse", "10.00");
        Product productTwo = saveProduct("ORD-SKU-3", "Keyboard", "25.50");
        Warehouse warehouseOne = saveWarehouse("Warehouse One", "Haifa");
        Warehouse warehouseTwo = saveWarehouse("Warehouse Two", "Tel Aviv");

        Inventory inventoryOne = saveInventory(productOne, warehouseOne, 10);
        Inventory inventoryTwo = saveInventory(productTwo, warehouseTwo, 5);

        CreateOrderRequest request = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(
                        productOne.getId(),
                        warehouseOne.getId(),
                        2
                ),
                new CreateOrderItemRequest(
                        productTwo.getId(),
                        warehouseTwo.getId(),
                        3
                )
        ));

        // Act
        Order order = orderService.createOrder(request);

        // Assert
        assertEquals(OrderStatus.RESERVED, order.getStatus());
        assertEquals(0, new BigDecimal("96.50")
                .compareTo(order.getTotalAmount()));
        assertEquals(2, order.getItems().size());

        Inventory updatedOne = inventoryRepository
                .findById(inventoryOne.getId())
                .orElseThrow();
        assertEquals(2, updatedOne.getReserved());
        assertEquals(8, updatedOne.getAvailable());

        Inventory updatedTwo = inventoryRepository
                .findById(inventoryTwo.getId())
                .orElseThrow();
        assertEquals(3, updatedTwo.getReserved());
        assertEquals(2, updatedTwo.getAvailable());

        assertEquals(1, inventoryMovementRepository
                .findAllByInventoryIdOrderByCreatedAtDesc(inventoryOne.getId())
                .size());
        assertEquals(1, inventoryMovementRepository
                .findAllByInventoryIdOrderByCreatedAtDesc(inventoryTwo.getId())
                .size());
    }

    @Test
    void createOrder_shouldRejectDuplicateItemsWithoutReservingStock() {
        // Arrange
        Product product = saveProduct("ORD-SKU-4", "Monitor", "150.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 4", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 10);

        CreateOrderRequest request = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(
                        product.getId(),
                        warehouse.getId(),
                        1
                ),
                new CreateOrderItemRequest(
                        product.getId(),
                        warehouse.getId(),
                        2
                )
        ));

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> orderService.createOrder(request)
        );

        assertEquals(0, orderRepository.count());
        assertEquals(0, inventoryMovementRepository.count());

        Inventory unchanged = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();
        assertEquals(10, unchanged.getOnHand());
        assertEquals(0, unchanged.getReserved());
    }

    @Test
    void createOrder_shouldRejectOrderWhenStockIsInsufficient() {
        // Arrange
        Product product = saveProduct("ORD-SKU-5", "Desk", "200.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 5", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 1);

        CreateOrderRequest request = request(
                product.getId(),
                warehouse.getId(),
                2
        );

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> orderService.createOrder(request)
        );

        assertEquals(0, orderRepository.count());
        assertEquals(0, inventoryMovementRepository.count());

        Inventory unchanged = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();
        assertEquals(1, unchanged.getOnHand());
        assertEquals(0, unchanged.getReserved());
    }

    @Test
    void createOrder_shouldRollbackEarlierReservationsWhenLaterItemFails() {
        // Arrange
        Product availableProduct =
                saveProduct("ORD-SKU-6", "Available Product", "10.00");
        Product limitedProduct =
                saveProduct("ORD-SKU-7", "Limited Product", "10.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 6", "Haifa");

        Inventory availableInventory = saveInventory(
                availableProduct,
                warehouse,
                5
        );
        Inventory limitedInventory = saveInventory(
                limitedProduct,
                warehouse,
                1
        );

        // Items are processed in product ID order, so the first reservation
        // succeeds and the second one fails.
        CreateOrderRequest request = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(
                        availableProduct.getId(),
                        warehouse.getId(),
                        2
                ),
                new CreateOrderItemRequest(
                        limitedProduct.getId(),
                        warehouse.getId(),
                        3
                )
        ));

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> orderService.createOrder(request)
        );

        assertEquals(0, orderRepository.count());
        assertEquals(0, orderItemRepository.count());
        assertEquals(0, inventoryMovementRepository.count());

        Inventory unchangedAvailable = inventoryRepository
                .findById(availableInventory.getId())
                .orElseThrow();
        assertEquals(5, unchangedAvailable.getOnHand());
        assertEquals(0, unchangedAvailable.getReserved());

        Inventory unchangedLimited = inventoryRepository
                .findById(limitedInventory.getId())
                .orElseThrow();
        assertEquals(1, unchangedLimited.getOnHand());
        assertEquals(0, unchangedLimited.getReserved());
    }

    @Test
    void createOrder_shouldThrowExceptionWhenInventoryDoesNotExist() {
        // Arrange
        Product product = saveProduct("ORD-SKU-8", "Chair", "40.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 8", "Haifa");

        CreateOrderRequest request = request(
                product.getId(),
                warehouse.getId(),
                1
        );

        // Act & Assert
        assertThrows(
                ResourceNotFoundException.class,
                () -> orderService.createOrder(request)
        );

        assertEquals(0, orderRepository.count());
        assertEquals(0, inventoryMovementRepository.count());
    }

    @Test
    void cancelOrder_shouldReleaseReservationAndSaveMovement() {
        // Arrange
        Product product = saveProduct("ORD-SKU-9", "Laptop", "100.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 9", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 10);

        Order createdOrder = orderService.createOrder(request(
                product.getId(),
                warehouse.getId(),
                3
        ));

        // Act
        Order cancelledOrder = orderService.cancelOrder(createdOrder.getId());

        // Assert
        assertEquals(OrderStatus.CANCELLED, cancelledOrder.getStatus());

        Order persistedOrder = orderRepository.findById(createdOrder.getId())
                .orElseThrow();
        assertEquals(OrderStatus.CANCELLED, persistedOrder.getStatus());

        Inventory updatedInventory = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();
        assertEquals(10, updatedInventory.getOnHand());
        assertEquals(0, updatedInventory.getReserved());
        assertEquals(10, updatedInventory.getAvailable());

        List<InventoryMovement> movements = inventoryMovementRepository
                .findAllByInventoryIdOrderByCreatedAtDesc(inventory.getId());
        assertEquals(2, movements.size());

        InventoryMovement releaseMovement = movementOfType(
                movements,
                InventoryMovementType.RESERVATION_RELEASED
        );
        assertEquals(0, releaseMovement.getOnHandChange());
        assertEquals(-3, releaseMovement.getReservedChange());
        assertEquals("Order cancellation", releaseMovement.getReason());
    }

    @Test
    void cancelOrder_shouldRejectOrderThatIsAlreadyCancelled() {
        // Arrange
        Product product = saveProduct("ORD-SKU-10", "Laptop", "100.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 10", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 10);

        Order createdOrder = orderService.createOrder(request(
                product.getId(),
                warehouse.getId(),
                2
        ));
        orderService.cancelOrder(createdOrder.getId());

        // Act & Assert
        assertThrows(
                IllegalStateException.class,
                () -> orderService.cancelOrder(createdOrder.getId())
        );

        Order persistedOrder = orderRepository.findById(createdOrder.getId())
                .orElseThrow();
        assertEquals(OrderStatus.CANCELLED, persistedOrder.getStatus());

        Inventory unchanged = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();
        assertEquals(10, unchanged.getOnHand());
        assertEquals(0, unchanged.getReserved());
        assertEquals(2, inventoryMovementRepository
                .findAllByInventoryIdOrderByCreatedAtDesc(inventory.getId())
                .size());
    }

    @Test
    void cancelOrder_shouldThrowExceptionWhenOrderDoesNotExist() {
        // Act & Assert
        assertThrows(
                ResourceNotFoundException.class,
                () -> orderService.cancelOrder(999999L)
        );
    }

    @Test
    void fulfillOrder_shouldDispatchStockAndSaveMovement() {
        // Arrange
        Product product = saveProduct("ORD-SKU-11", "Laptop", "100.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 11", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 10);

        Order createdOrder = orderService.createOrder(request(
                product.getId(),
                warehouse.getId(),
                3
        ));

        // Act
        Order fulfilledOrder = orderService.fulfillOrder(createdOrder.getId());

        // Assert
        assertEquals(OrderStatus.FULFILLED, fulfilledOrder.getStatus());

        Order persistedOrder = orderRepository.findById(createdOrder.getId())
                .orElseThrow();
        assertEquals(OrderStatus.FULFILLED, persistedOrder.getStatus());

        Inventory updatedInventory = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();
        assertEquals(7, updatedInventory.getOnHand());
        assertEquals(0, updatedInventory.getReserved());
        assertEquals(7, updatedInventory.getAvailable());

        List<InventoryMovement> movements = inventoryMovementRepository
                .findAllByInventoryIdOrderByCreatedAtDesc(inventory.getId());
        assertEquals(2, movements.size());

        InventoryMovement dispatchMovement = movementOfType(
                movements,
                InventoryMovementType.STOCK_DISPATCHED
        );
        assertEquals(-3, dispatchMovement.getOnHandChange());
        assertEquals(-3, dispatchMovement.getReservedChange());
        assertEquals("Order fulfillment", dispatchMovement.getReason());
    }

    @Test
    void fulfillOrder_shouldRejectOrderThatIsAlreadyFulfilled() {
        // Arrange
        Product product = saveProduct("ORD-SKU-12", "Laptop", "100.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 12", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 10);

        Order createdOrder = orderService.createOrder(request(
                product.getId(),
                warehouse.getId(),
                3
        ));
        orderService.fulfillOrder(createdOrder.getId());

        // Act & Assert
        assertThrows(
                IllegalStateException.class,
                () -> orderService.fulfillOrder(createdOrder.getId())
        );

        Order persistedOrder = orderRepository.findById(createdOrder.getId())
                .orElseThrow();
        assertEquals(OrderStatus.FULFILLED, persistedOrder.getStatus());

        Inventory unchanged = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();
        assertEquals(7, unchanged.getOnHand());
        assertEquals(0, unchanged.getReserved());
        assertEquals(2, inventoryMovementRepository
                .findAllByInventoryIdOrderByCreatedAtDesc(inventory.getId())
                .size());
    }

    @Test
    void fulfillOrder_shouldThrowExceptionWhenOrderDoesNotExist() {
        // Act & Assert
        assertThrows(
                ResourceNotFoundException.class,
                () -> orderService.fulfillOrder(999999L)
        );
    }

    @Test
    void fulfillOrder_shouldRollbackStatusWhenStockCannotBeDispatched() {
        // Arrange
        Product product = saveProduct("ORD-SKU-13", "Laptop", "100.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 13", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 10);

        Order createdOrder = orderService.createOrder(request(
                product.getId(),
                warehouse.getId(),
                3
        ));

        // Simulate stock reservation no longer covering the order quantity.
        Inventory modifiedInventory = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();
        modifiedInventory.setReserved(1);
        inventoryRepository.saveAndFlush(modifiedInventory);

        // Act & Assert
        assertThrows(
                IllegalStateException.class,
                () -> orderService.fulfillOrder(createdOrder.getId())
        );

        Order persistedOrder = orderRepository.findById(createdOrder.getId())
                .orElseThrow();
        assertEquals(OrderStatus.RESERVED, persistedOrder.getStatus());

        Inventory unchanged = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();
        assertEquals(10, unchanged.getOnHand());
        assertEquals(1, unchanged.getReserved());

        List<InventoryMovement> movements = inventoryMovementRepository
                .findAllByInventoryIdOrderByCreatedAtDesc(inventory.getId());
        assertEquals(1, movements.size());
        assertEquals(
                InventoryMovementType.STOCK_RESERVED,
                movements.getFirst().getMovementType()
        );
    }

    @Test
    void createOrder_shouldPreventConcurrentOrdersFromOversellingStock()
            throws Exception {
        // Arrange
        Product product = saveProduct("ORD-SKU-14", "Limited Item", "50.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 14", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 1);

        CreateOrderRequest request = request(
                product.getId(),
                warehouse.getId(),
                1
        );

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {
            // Act: submit two concurrent order attempts for the last unit
            Future<Boolean> attemptA = executor.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    orderService.createOrder(request);
                    return true;
                } catch (IllegalArgumentException exception) {
                    return false;
                }
            });

            Future<Boolean> attemptB = executor.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    orderService.createOrder(request);
                    return true;
                } catch (IllegalArgumentException exception) {
                    return false;
                }
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            boolean resultA = attemptA.get(10, TimeUnit.SECONDS);
            boolean resultB = attemptB.get(10, TimeUnit.SECONDS);

            // Assert: exactly one order should succeed
            assertNotEquals(resultA, resultB);
            assertEquals(1, orderRepository.count());
            assertEquals(1, orderItemRepository.count());
            assertEquals(1, inventoryMovementRepository.count());

            Inventory updatedInventory = inventoryRepository
                    .findById(inventory.getId())
                    .orElseThrow();
            assertEquals(1, updatedInventory.getOnHand());
            assertEquals(1, updatedInventory.getReserved());
            assertEquals(0, updatedInventory.getAvailable());

        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void createOrder_shouldReturnExistingOrderForSameIdempotencyKey() {
        // Arrange
        Product product = saveProduct("ORD-SKU-15", "Idempotent Laptop", "100.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 15", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 10);

        CreateOrderRequest request = request(
                product.getId(),
                warehouse.getId(),
                3
        );

        // Act
        Order firstOrder = orderService.createOrder(request, "order-idem-1");
        Order repeatedOrder = orderService.createOrder(request, "order-idem-1");

        // Assert
        assertEquals(firstOrder.getId(), repeatedOrder.getId());
        assertEquals("order-idem-1", repeatedOrder.getIdempotencyKey());
        assertEquals(
                OrderRequestFingerprint.compute(request),
                repeatedOrder.getRequestHash()
        );
        assertEquals(1, orderRepository.count());
        assertEquals(1, orderItemRepository.count());
        assertEquals(1, inventoryMovementRepository.count());

        Inventory updatedInventory = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();
        assertEquals(10, updatedInventory.getOnHand());
        assertEquals(3, updatedInventory.getReserved());
        assertEquals(7, updatedInventory.getAvailable());
    }

    @Test
    void createOrder_shouldRejectSameIdempotencyKeyWithDifferentPayload() {
        // Arrange
        Product product = saveProduct("ORD-SKU-15B", "Idempotent Conflict Item", "100.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 15B", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 10);

        CreateOrderRequest firstRequest = request(
                product.getId(),
                warehouse.getId(),
                3
        );
        CreateOrderRequest conflictingRequest = request(
                product.getId(),
                warehouse.getId(),
                2
        );

        orderService.createOrder(firstRequest, "order-idem-conflict");

        // Act & Assert
        assertThrows(
                IdempotencyConflictException.class,
                () -> orderService.createOrder(
                        conflictingRequest,
                        "order-idem-conflict"
                )
        );

        assertEquals(1, orderRepository.count());
        assertEquals(1, orderItemRepository.count());
        assertEquals(1, inventoryMovementRepository.count());

        Inventory updatedInventory = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();
        assertEquals(10, updatedInventory.getOnHand());
        assertEquals(3, updatedInventory.getReserved());
        assertEquals(7, updatedInventory.getAvailable());
    }

    @Test
    void createOrder_shouldHandleConcurrentRequestsWithSameIdempotencyKey()
            throws Exception {
        // Arrange
        Product product = saveProduct("ORD-SKU-16", "Concurrent Idempotent Item", "50.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 16", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 10);

        CreateOrderRequest request = request(
                product.getId(),
                warehouse.getId(),
                2
        );

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {
            // Act: submit two concurrent requests with the same idempotency key
            Future<Order> attemptA = executor.submit(() -> {
                ready.countDown();
                start.await();
                return orderService.createOrder(request, "order-idem-concurrent");
            });

            Future<Order> attemptB = executor.submit(() -> {
                ready.countDown();
                start.await();
                return orderService.createOrder(request, "order-idem-concurrent");
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            Order orderA = attemptA.get(10, TimeUnit.SECONDS);
            Order orderB = attemptB.get(10, TimeUnit.SECONDS);

            // Assert: both callers receive the same order and stock is reserved once
            assertEquals(orderA.getId(), orderB.getId());
            assertEquals(1, orderRepository.count());
            assertEquals(1, orderItemRepository.count());
            assertEquals(1, inventoryMovementRepository.count());

            Inventory updatedInventory = inventoryRepository
                    .findById(inventory.getId())
                    .orElseThrow();
            assertEquals(10, updatedInventory.getOnHand());
            assertEquals(2, updatedInventory.getReserved());
            assertEquals(8, updatedInventory.getAvailable());

        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void createOrder_shouldRejectConflictingPayloadForConcurrentSameIdempotencyKey()
            throws Exception {
        // Arrange
        Product product = saveProduct("ORD-SKU-16B", "Concurrent Conflict Item", "50.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 16B", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 10);

        CreateOrderRequest requestA = request(
                product.getId(),
                warehouse.getId(),
                2
        );
        CreateOrderRequest requestB = request(
                product.getId(),
                warehouse.getId(),
                3
        );

        // Act
        List<String> outcomes = runConcurrently(
                () -> orderService.createOrder(
                        requestA,
                        "order-idem-concurrent-conflict"
                ).getStatus().name(),
                () -> orderService.createOrder(
                        requestB,
                        "order-idem-concurrent-conflict"
                ).getStatus().name()
        );

        // Assert: exactly one payload reserves stock; the other is rejected
        assertEquals(1, outcomes.stream().filter("RESERVED"::equals).count());
        assertEquals(1, outcomes.stream().filter("CONFLICT"::equals).count());
        assertEquals(1, orderRepository.count());
        assertEquals(1, orderItemRepository.count());
        assertEquals(1, inventoryMovementRepository.count());

        Order persistedOrder = orderRepository.findWithItemsById(
                orderRepository.findAll().getFirst().getId()
        ).orElseThrow();
        int orderedQuantity = persistedOrder.getItems().getFirst().getQuantity();

        Inventory updatedInventory = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();
        assertEquals(10, updatedInventory.getOnHand());
        assertEquals(orderedQuantity, updatedInventory.getReserved());
        assertEquals(10 - orderedQuantity, updatedInventory.getAvailable());
    }

    @Test
    void getOrdersAndGetOrderById_shouldReturnReadModelsWithFilteringAndPagination() {
        // Arrange
        Product product = saveProduct("ORD-SKU-17", "Read Model Item", "10.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 17", "Haifa");
        saveInventory(product, warehouse, 10);

        Order firstOrder = orderService.createOrder(
                request(product.getId(), warehouse.getId(), 1),
                "order-read-1"
        );
        Order secondOrder = orderService.createOrder(
                request(product.getId(), warehouse.getId(), 2),
                "order-read-2"
        );
        Order thirdOrder = orderService.createOrder(
                request(product.getId(), warehouse.getId(), 3),
                "order-read-3"
        );
        orderService.cancelOrder(secondOrder.getId());

        // Act
        PageResponse<OrderResponse> reservedPage = orderService.getOrders(
                OrderStatus.RESERVED,
                PageRequest.of(0, 1)
        );
        PageResponse<OrderResponse> allOrders = orderService.getOrders(
                null,
                PageRequest.of(0, 10)
        );
        OrderResponse orderResponse = orderService.getOrderById(firstOrder.getId());

        // Assert
        assertEquals(2, reservedPage.totalElements());
        assertEquals(2, reservedPage.totalPages());
        assertEquals(1, reservedPage.content().size());
        assertEquals(OrderStatus.RESERVED, reservedPage.content().getFirst().status());
        assertEquals(3, allOrders.totalElements());
        assertEquals(3, allOrders.content().size());
        assertTrue(allOrders.content().stream().anyMatch(
                response -> response.id().equals(thirdOrder.getId())
        ));

        assertEquals(firstOrder.getId(), orderResponse.id());
        assertEquals(OrderStatus.RESERVED, orderResponse.status());
        assertEquals(new BigDecimal("10.00"), orderResponse.totalAmount());
        assertEquals(1, orderResponse.items().size());
        assertEquals(product.getId(), orderResponse.items().getFirst().productId());
        assertEquals("Read Model Item", orderResponse.items().getFirst().productName());
        assertEquals(warehouse.getId(), orderResponse.items().getFirst().warehouseId());
        assertEquals("Main Warehouse 17", orderResponse.items().getFirst().warehouseName());
        assertEquals(1, orderResponse.items().getFirst().quantity());
        assertEquals(new BigDecimal("10.00"), orderResponse.items().getFirst().subtotal());

        assertThrows(
                ResourceNotFoundException.class,
                () -> orderService.getOrderById(secondOrder.getId() + 1000L)
        );
    }

    private List<String> runConcurrently(
            Callable<String> firstAction,
            Callable<String> secondAction
    ) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {
            Future<String> first = executor.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    return firstAction.call();
                } catch (IllegalStateException exception) {
                    return "REJECTED";
                } catch (IdempotencyConflictException exception) {
                    return "CONFLICT";
                }
            });

            Future<String> second = executor.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    return secondAction.call();
                } catch (IllegalStateException exception) {
                    return "REJECTED";
                } catch (IdempotencyConflictException exception) {
                    return "CONFLICT";
                }
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            return List.of(
                    first.get(10, TimeUnit.SECONDS),
                    second.get(10, TimeUnit.SECONDS)
            );
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void cancelOrder_shouldAllowOnlyOneConcurrentCancellation()
            throws Exception {
        // Arrange
        Product product = saveProduct("ORD-SKU-18", "Concurrent Cancel Item", "100.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 18", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 10);

        Order order = orderService.createOrder(
                request(product.getId(), warehouse.getId(), 3)
        );

        // Act
        List<String> outcomes = runConcurrently(
                () -> orderService.cancelOrder(order.getId())
                        .getStatus().name(),
                () -> orderService.cancelOrder(order.getId())
                        .getStatus().name()
        );

        // Assert
        assertEquals(1, outcomes.stream().filter("CANCELLED"::equals).count());
        assertEquals(1, outcomes.stream().filter("REJECTED"::equals).count());

        Order persistedOrder = orderRepository.findById(order.getId())
                .orElseThrow();
        assertEquals(OrderStatus.CANCELLED, persistedOrder.getStatus());

        Inventory updatedInventory = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();
        assertEquals(10, updatedInventory.getOnHand());
        assertEquals(0, updatedInventory.getReserved());
        assertEquals(10, updatedInventory.getAvailable());

        List<InventoryMovement> movements = inventoryMovementRepository
                .findAllByInventoryIdOrderByCreatedAtDesc(inventory.getId());
        assertEquals(2, movements.size());
        assertEquals(1, movements.stream().filter(
                movement -> movement.getMovementType()
                        == InventoryMovementType.RESERVATION_RELEASED
        ).count());
        assertEquals(
                -3,
                movementOfType(
                        movements,
                        InventoryMovementType.RESERVATION_RELEASED
                ).getReservedChange()
        );
    }

    @Test
    void fulfillOrder_shouldAllowOnlyOneConcurrentFulfillment()
            throws Exception {
        // Arrange
        Product product = saveProduct("ORD-SKU-19", "Concurrent Fulfill Item", "100.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 19", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 10);

        Order order = orderService.createOrder(
                request(product.getId(), warehouse.getId(), 3)
        );

        // Act
        List<String> outcomes = runConcurrently(
                () -> orderService.fulfillOrder(order.getId())
                        .getStatus().name(),
                () -> orderService.fulfillOrder(order.getId())
                        .getStatus().name()
        );

        // Assert
        assertEquals(1, outcomes.stream().filter("FULFILLED"::equals).count());
        assertEquals(1, outcomes.stream().filter("REJECTED"::equals).count());

        Order persistedOrder = orderRepository.findById(order.getId())
                .orElseThrow();
        assertEquals(OrderStatus.FULFILLED, persistedOrder.getStatus());

        Inventory updatedInventory = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();
        assertEquals(7, updatedInventory.getOnHand());
        assertEquals(0, updatedInventory.getReserved());
        assertEquals(7, updatedInventory.getAvailable());

        List<InventoryMovement> movements = inventoryMovementRepository
                .findAllByInventoryIdOrderByCreatedAtDesc(inventory.getId());
        assertEquals(2, movements.size());
        assertEquals(1, movements.stream().filter(
                movement -> movement.getMovementType()
                        == InventoryMovementType.STOCK_DISPATCHED
        ).count());
        InventoryMovement dispatchMovement = movementOfType(
                movements,
                InventoryMovementType.STOCK_DISPATCHED
        );
        assertEquals(-3, dispatchMovement.getOnHandChange());
        assertEquals(-3, dispatchMovement.getReservedChange());
    }

    @Test
    void cancelAndFulfillConcurrently_shouldApplyOnlyOneTerminalTransition()
            throws Exception {
        // Arrange
        Product product = saveProduct("ORD-SKU-20", "Concurrent Transition Item", "100.00");
        Warehouse warehouse = saveWarehouse("Main Warehouse 20", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 10);

        Order order = orderService.createOrder(
                request(product.getId(), warehouse.getId(), 3)
        );

        // Act
        List<String> outcomes = runConcurrently(
                () -> orderService.cancelOrder(order.getId())
                        .getStatus().name(),
                () -> orderService.fulfillOrder(order.getId())
                        .getStatus().name()
        );

        // Assert
        assertEquals(1, outcomes.stream().filter(
                outcome -> outcome.equals("CANCELLED")
                        || outcome.equals("FULFILLED")
        ).count());
        assertEquals(1, outcomes.stream().filter("REJECTED"::equals).count());

        Order persistedOrder = orderRepository.findById(order.getId())
                .orElseThrow();
        Inventory updatedInventory = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();
        List<InventoryMovement> movements = inventoryMovementRepository
                .findAllByInventoryIdOrderByCreatedAtDesc(inventory.getId());

        assertEquals(2, movements.size());
        assertEquals(1, movements.stream().filter(
                movement -> movement.getMovementType()
                        == InventoryMovementType.STOCK_RESERVED
        ).count());

        if (persistedOrder.getStatus() == OrderStatus.CANCELLED) {
            assertEquals(10, updatedInventory.getOnHand());
            assertEquals(0, updatedInventory.getReserved());
            assertEquals(10, updatedInventory.getAvailable());
            assertEquals(1, movements.stream().filter(
                    movement -> movement.getMovementType()
                            == InventoryMovementType.RESERVATION_RELEASED
            ).count());
            assertEquals(0, movements.stream().filter(
                    movement -> movement.getMovementType()
                            == InventoryMovementType.STOCK_DISPATCHED
            ).count());
        } else {
            assertEquals(OrderStatus.FULFILLED, persistedOrder.getStatus());
            assertEquals(7, updatedInventory.getOnHand());
            assertEquals(0, updatedInventory.getReserved());
            assertEquals(7, updatedInventory.getAvailable());
            assertEquals(1, movements.stream().filter(
                    movement -> movement.getMovementType()
                            == InventoryMovementType.STOCK_DISPATCHED
            ).count());
            assertEquals(0, movements.stream().filter(
                    movement -> movement.getMovementType()
                            == InventoryMovementType.RESERVATION_RELEASED
            ).count());
        }
    }
}
