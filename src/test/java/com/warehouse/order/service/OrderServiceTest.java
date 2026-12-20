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
import com.warehouse.order.repository.OrderRepository;
import com.warehouse.product.entity.Product;
import com.warehouse.product.repository.ProductRepository;
import com.warehouse.warehouse.entity.Warehouse;
import com.warehouse.warehouse.repository.WarehouseRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private InventoryRepository inventoryRepository;

    @Mock
    private InventoryMovementRepository inventoryMovementRepository;

    @Mock
    private ProductRepository productRepository;

    @Mock
    private WarehouseRepository warehouseRepository;

    @InjectMocks
    private OrderService orderService;

    private Product product(Long id, BigDecimal price) {
        Product product = new Product(
                "SKU-" + id,
                "Product " + id,
                "Test product",
                price
        );
        ReflectionTestUtils.setField(product, "id", id);
        return product;
    }

    private Warehouse warehouse(Long id) {
        Warehouse warehouse = new Warehouse(
                "Warehouse " + id,
                "Test location"
        );
        ReflectionTestUtils.setField(warehouse, "id", id);
        return warehouse;
    }

    private Inventory inventory(
            Long id,
            Product product,
            Warehouse warehouse,
            int onHand,
            int reserved
    ) {
        Inventory inventory = new Inventory(product, warehouse, onHand);
        inventory.setReserved(reserved);
        ReflectionTestUtils.setField(inventory, "id", id);
        return inventory;
    }

    private Order reservedOrder(
            Long id,
            Product product,
            Warehouse warehouse,
            int quantity,
            BigDecimal unitPrice
    ) {
        Order order = new Order();
        ReflectionTestUtils.setField(order, "id", id);
        order.addItem(new OrderItem(product, warehouse, quantity, unitPrice));
        order.calculateTotalAmount();
        return order;
    }

    @Test
    void createOrder_shouldReserveStockSaveMovementAndPersistOrder() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);

        Inventory inventory = inventory(1L, product, warehouse, 15, 5);
        Inventory updatedInventory = inventory(1L, product, warehouse, 15, 8);

        CreateOrderRequest request = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(10L, 20L, 3)
        ));

        when(productRepository.findById(10L))
                .thenReturn(Optional.of(product));
        when(warehouseRepository.findById(20L))
                .thenReturn(Optional.of(warehouse));
        when(inventoryRepository.findByProductIdAndWarehouseId(10L, 20L))
                .thenReturn(Optional.of(inventory), Optional.of(updatedInventory));
        when(inventoryRepository.reserveStock(1L, 3))
                .thenReturn(1);
        when(orderRepository.save(any(Order.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        Order result = orderService.createOrder(request);

        // Assert
        assertNotNull(result);
        assertEquals(OrderStatus.RESERVED, result.getStatus());
        assertEquals(new BigDecimal("75.00"), result.getTotalAmount());
        assertEquals(1, result.getItems().size());

        OrderItem savedItem = result.getItems().getFirst();
        assertSame(product, savedItem.getProduct());
        assertSame(warehouse, savedItem.getWarehouse());
        assertEquals(3, savedItem.getQuantity());
        assertEquals(new BigDecimal("25.00"), savedItem.getUnitPrice());
        assertSame(result, savedItem.getOrder());

        verify(inventoryRepository).reserveStock(1L, 3);

        ArgumentCaptor<InventoryMovement> movementCaptor =
                ArgumentCaptor.forClass(InventoryMovement.class);
        verify(inventoryMovementRepository).save(movementCaptor.capture());

        InventoryMovement savedMovement = movementCaptor.getValue();
        assertSame(updatedInventory, savedMovement.getInventory());
        assertEquals(
                InventoryMovementType.STOCK_RESERVED,
                savedMovement.getMovementType()
        );
        assertEquals(0, savedMovement.getOnHandChange());
        assertEquals(3, savedMovement.getReservedChange());
        assertEquals("Order reservation", savedMovement.getReason());

        verify(orderRepository).save(result);
    }

    @Test
    void createOrder_shouldCalculateTotalForMultipleItems() {
        // Arrange
        Product productOne = product(1L, new BigDecimal("10.00"));
        Product productTwo = product(2L, new BigDecimal("20.00"));
        Warehouse warehouseOne = warehouse(1L);
        Warehouse warehouseTwo = warehouse(2L);

        Inventory inventoryOne = inventory(101L, productOne, warehouseOne, 10, 0);
        Inventory updatedOne = inventory(101L, productOne, warehouseOne, 10, 2);
        Inventory inventoryTwo = inventory(102L, productTwo, warehouseTwo, 10, 0);
        Inventory updatedTwo = inventory(102L, productTwo, warehouseTwo, 10, 1);

        CreateOrderRequest request = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(2L, 2L, 1),
                new CreateOrderItemRequest(1L, 1L, 2)
        ));

        when(productRepository.findById(1L)).thenReturn(Optional.of(productOne));
        when(productRepository.findById(2L)).thenReturn(Optional.of(productTwo));
        when(warehouseRepository.findById(1L)).thenReturn(Optional.of(warehouseOne));
        when(warehouseRepository.findById(2L)).thenReturn(Optional.of(warehouseTwo));
        when(inventoryRepository.findByProductIdAndWarehouseId(1L, 1L))
                .thenReturn(Optional.of(inventoryOne), Optional.of(updatedOne));
        when(inventoryRepository.findByProductIdAndWarehouseId(2L, 2L))
                .thenReturn(Optional.of(inventoryTwo), Optional.of(updatedTwo));
        when(inventoryRepository.reserveStock(101L, 2)).thenReturn(1);
        when(inventoryRepository.reserveStock(102L, 1)).thenReturn(1);
        when(orderRepository.save(any(Order.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        Order result = orderService.createOrder(request);

        // Assert
        assertEquals(OrderStatus.RESERVED, result.getStatus());
        assertEquals(new BigDecimal("40.00"), result.getTotalAmount());
        assertEquals(2, result.getItems().size());

        verify(inventoryRepository).reserveStock(101L, 2);
        verify(inventoryRepository).reserveStock(102L, 1);

        ArgumentCaptor<InventoryMovement> movementCaptor =
                ArgumentCaptor.forClass(InventoryMovement.class);
        verify(inventoryMovementRepository, times(2))
                .save(movementCaptor.capture());

        List<InventoryMovement> movements = movementCaptor.getAllValues();
        assertTrue(movements.stream().allMatch(
                movement -> movement.getMovementType()
                        == InventoryMovementType.STOCK_RESERVED
        ));
        assertTrue(movements.stream().allMatch(
                movement -> movement.getOnHandChange() == 0
        ));
        assertTrue(movements.stream().anyMatch(
                movement -> movement.getReservedChange() == 2
        ));
        assertTrue(movements.stream().anyMatch(
                movement -> movement.getReservedChange() == 1
        ));
    }

    @Test
    void createOrder_shouldRejectDuplicateProductAndWarehouseItems() {
        // Arrange
        CreateOrderRequest request = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(10L, 20L, 1),
                new CreateOrderItemRequest(10L, 20L, 2)
        ));

        // Act & Assert
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> orderService.createOrder(request)
        );

        assertTrue(exception.getMessage().contains("Duplicate"));
        verifyNoInteractions(
                orderRepository,
                inventoryRepository,
                inventoryMovementRepository,
                productRepository,
                warehouseRepository
        );
    }

    @Test
    void createOrder_shouldThrowExceptionWhenProductDoesNotExist() {
        // Arrange
        CreateOrderRequest request = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(10L, 20L, 1)
        ));

        when(productRepository.findById(10L))
                .thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(
                ResourceNotFoundException.class,
                () -> orderService.createOrder(request)
        );

        verifyNoInteractions(
                warehouseRepository,
                inventoryRepository,
                inventoryMovementRepository
        );
        verify(orderRepository, never()).save(any());
    }

    @Test
    void createOrder_shouldThrowExceptionWhenWarehouseDoesNotExist() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        CreateOrderRequest request = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(10L, 20L, 1)
        ));

        when(productRepository.findById(10L))
                .thenReturn(Optional.of(product));
        when(warehouseRepository.findById(20L))
                .thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(
                ResourceNotFoundException.class,
                () -> orderService.createOrder(request)
        );

        verifyNoInteractions(
                inventoryRepository,
                inventoryMovementRepository
        );
        verify(orderRepository, never()).save(any());
    }

    @Test
    void createOrder_shouldThrowExceptionWhenInventoryDoesNotExist() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        CreateOrderRequest request = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(10L, 20L, 1)
        ));

        when(productRepository.findById(10L))
                .thenReturn(Optional.of(product));
        when(warehouseRepository.findById(20L))
                .thenReturn(Optional.of(warehouse));
        when(inventoryRepository.findByProductIdAndWarehouseId(10L, 20L))
                .thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(
                ResourceNotFoundException.class,
                () -> orderService.createOrder(request)
        );

        verify(inventoryRepository, never())
                .reserveStock(anyLong(), anyInt());
        verifyNoInteractions(inventoryMovementRepository);
        verify(orderRepository, never()).save(any());
    }

    @Test
    void createOrder_shouldThrowExceptionWhenStockIsInsufficient() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        Inventory inventory = inventory(1L, product, warehouse, 15, 15);

        CreateOrderRequest request = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(10L, 20L, 3)
        ));

        when(productRepository.findById(10L))
                .thenReturn(Optional.of(product));
        when(warehouseRepository.findById(20L))
                .thenReturn(Optional.of(warehouse));
        when(inventoryRepository.findByProductIdAndWarehouseId(10L, 20L))
                .thenReturn(Optional.of(inventory));
        when(inventoryRepository.reserveStock(1L, 3))
                .thenReturn(0);

        // Act & Assert
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> orderService.createOrder(request)
        );

        assertTrue(exception.getMessage().contains("Insufficient stock"));
        verify(inventoryRepository).reserveStock(1L, 3);
        verifyNoInteractions(inventoryMovementRepository);
        verify(orderRepository, never()).save(any());
    }

    @Test
    void cancelOrder_shouldReleaseReservationAndSaveMovement() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        Order order = reservedOrder(
                100L,
                product,
                warehouse,
                3,
                new BigDecimal("25.00")
        );

        Inventory inventory = inventory(1L, product, warehouse, 15, 8);
        Inventory updatedInventory = inventory(1L, product, warehouse, 15, 5);

        when(orderRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(order));
        when(inventoryRepository.findByProductIdAndWarehouseId(10L, 20L))
                .thenReturn(Optional.of(inventory), Optional.of(updatedInventory));
        when(inventoryRepository.releaseReservation(1L, 3))
                .thenReturn(1);
        when(orderRepository.save(any(Order.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        Order result = orderService.cancelOrder(100L);

        // Assert
        assertEquals(OrderStatus.CANCELLED, result.getStatus());
        verify(inventoryRepository).releaseReservation(1L, 3);

        ArgumentCaptor<InventoryMovement> movementCaptor =
                ArgumentCaptor.forClass(InventoryMovement.class);
        verify(inventoryMovementRepository).save(movementCaptor.capture());

        InventoryMovement savedMovement = movementCaptor.getValue();
        assertSame(updatedInventory, savedMovement.getInventory());
        assertEquals(
                InventoryMovementType.RESERVATION_RELEASED,
                savedMovement.getMovementType()
        );
        assertEquals(0, savedMovement.getOnHandChange());
        assertEquals(-3, savedMovement.getReservedChange());
        assertEquals("Order cancellation", savedMovement.getReason());

        verify(orderRepository).save(result);
    }

    @Test
    void cancelOrder_shouldThrowExceptionWhenOrderDoesNotExist() {
        // Arrange
        when(orderRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(
                ResourceNotFoundException.class,
                () -> orderService.cancelOrder(100L)
        );

        verifyNoInteractions(
                inventoryRepository,
                inventoryMovementRepository
        );
        verify(orderRepository, never()).save(any());
    }

    @Test
    void cancelOrder_shouldRejectAlreadyCancelledOrder() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        Order order = reservedOrder(
                100L,
                product,
                warehouse,
                3,
                new BigDecimal("25.00")
        );
        order.cancel();

        when(orderRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(order));

        // Act & Assert
        assertThrows(
                IllegalStateException.class,
                () -> orderService.cancelOrder(100L)
        );

        verifyNoInteractions(
                inventoryRepository,
                inventoryMovementRepository
        );
        verify(orderRepository, never()).save(any());
    }

    @Test
    void cancelOrder_shouldRejectFulfilledOrder() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        Order order = reservedOrder(
                100L,
                product,
                warehouse,
                3,
                new BigDecimal("25.00")
        );
        order.fulfill();

        when(orderRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(order));

        // Act & Assert
        assertThrows(
                IllegalStateException.class,
                () -> orderService.cancelOrder(100L)
        );

        verifyNoInteractions(
                inventoryRepository,
                inventoryMovementRepository
        );
        verify(orderRepository, never()).save(any());
    }

    @Test
    void cancelOrder_shouldThrowExceptionWhenInventoryDoesNotExist() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        Order order = reservedOrder(
                100L,
                product,
                warehouse,
                3,
                new BigDecimal("25.00")
        );

        when(orderRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(order));
        when(inventoryRepository.findByProductIdAndWarehouseId(10L, 20L))
                .thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(
                ResourceNotFoundException.class,
                () -> orderService.cancelOrder(100L)
        );

        verify(inventoryRepository, never())
                .releaseReservation(anyLong(), anyInt());
        verifyNoInteractions(inventoryMovementRepository);
        verify(orderRepository, never()).save(any());
    }

    @Test
    void cancelOrder_shouldThrowExceptionWhenReservationCannotBeReleased() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        Order order = reservedOrder(
                100L,
                product,
                warehouse,
                3,
                new BigDecimal("25.00")
        );
        Inventory inventory = inventory(1L, product, warehouse, 15, 8);

        when(orderRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(order));
        when(inventoryRepository.findByProductIdAndWarehouseId(10L, 20L))
                .thenReturn(Optional.of(inventory));
        when(inventoryRepository.releaseReservation(1L, 3))
                .thenReturn(0);

        // Act & Assert
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> orderService.cancelOrder(100L)
        );

        assertTrue(exception.getMessage().contains("Could not release reservation"));
        verify(inventoryRepository).releaseReservation(1L, 3);
        verifyNoInteractions(inventoryMovementRepository);
        verify(orderRepository, never()).save(any());
    }

    @Test
    void fulfillOrder_shouldDispatchStockAndSaveMovement() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        Order order = reservedOrder(
                100L,
                product,
                warehouse,
                3,
                new BigDecimal("25.00")
        );

        Inventory inventory = inventory(1L, product, warehouse, 15, 3);
        Inventory updatedInventory = inventory(1L, product, warehouse, 12, 0);

        when(orderRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(order));
        when(inventoryRepository.findByProductIdAndWarehouseId(10L, 20L))
                .thenReturn(Optional.of(inventory), Optional.of(updatedInventory));
        when(inventoryRepository.dispatchStock(1L, 3))
                .thenReturn(1);
        when(orderRepository.save(any(Order.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        Order result = orderService.fulfillOrder(100L);

        // Assert
        assertEquals(OrderStatus.FULFILLED, result.getStatus());
        verify(inventoryRepository).dispatchStock(1L, 3);

        ArgumentCaptor<InventoryMovement> movementCaptor =
                ArgumentCaptor.forClass(InventoryMovement.class);
        verify(inventoryMovementRepository).save(movementCaptor.capture());

        InventoryMovement savedMovement = movementCaptor.getValue();
        assertSame(updatedInventory, savedMovement.getInventory());
        assertEquals(
                InventoryMovementType.STOCK_DISPATCHED,
                savedMovement.getMovementType()
        );
        assertEquals(-3, savedMovement.getOnHandChange());
        assertEquals(-3, savedMovement.getReservedChange());
        assertEquals("Order fulfillment", savedMovement.getReason());

        verify(orderRepository).save(result);
    }

    @Test
    void fulfillOrder_shouldProcessItemsInDeterministicOrder() {
        // Arrange
        Product productTen = product(10L, new BigDecimal("10.00"));
        Product productTwenty = product(20L, new BigDecimal("20.00"));
        Warehouse warehouseOne = warehouse(1L);
        Warehouse warehouseTwo = warehouse(2L);

        Order order = new Order();
        ReflectionTestUtils.setField(order, "id", 100L);
        order.addItem(new OrderItem(
                productTwenty,
                warehouseTwo,
                1,
                new BigDecimal("20.00")
        ));
        order.addItem(new OrderItem(
                productTen,
                warehouseTwo,
                2,
                new BigDecimal("10.00")
        ));
        order.addItem(new OrderItem(
                productTen,
                warehouseOne,
                3,
                new BigDecimal("10.00")
        ));

        Inventory inventoryA = inventory(101L, productTen, warehouseOne, 10, 3);
        Inventory updatedA = inventory(101L, productTen, warehouseOne, 7, 0);
        Inventory inventoryB = inventory(102L, productTen, warehouseTwo, 10, 2);
        Inventory updatedB = inventory(102L, productTen, warehouseTwo, 8, 0);
        Inventory inventoryC = inventory(103L, productTwenty, warehouseTwo, 10, 1);
        Inventory updatedC = inventory(103L, productTwenty, warehouseTwo, 9, 0);

        when(orderRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(order));
        when(inventoryRepository.findByProductIdAndWarehouseId(10L, 1L))
                .thenReturn(Optional.of(inventoryA), Optional.of(updatedA));
        when(inventoryRepository.findByProductIdAndWarehouseId(10L, 2L))
                .thenReturn(Optional.of(inventoryB), Optional.of(updatedB));
        when(inventoryRepository.findByProductIdAndWarehouseId(20L, 2L))
                .thenReturn(Optional.of(inventoryC), Optional.of(updatedC));
        when(inventoryRepository.dispatchStock(101L, 3)).thenReturn(1);
        when(inventoryRepository.dispatchStock(102L, 2)).thenReturn(1);
        when(inventoryRepository.dispatchStock(103L, 1)).thenReturn(1);
        when(orderRepository.save(any(Order.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        Order result = orderService.fulfillOrder(100L);

        // Assert
        assertEquals(OrderStatus.FULFILLED, result.getStatus());

        InOrder inOrder = inOrder(inventoryRepository);
        inOrder.verify(inventoryRepository).dispatchStock(101L, 3);
        inOrder.verify(inventoryRepository).dispatchStock(102L, 2);
        inOrder.verify(inventoryRepository).dispatchStock(103L, 1);
    }

    @Test
    void fulfillOrder_shouldThrowExceptionWhenOrderDoesNotExist() {
        // Arrange
        when(orderRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(
                ResourceNotFoundException.class,
                () -> orderService.fulfillOrder(100L)
        );

        verifyNoInteractions(
                inventoryRepository,
                inventoryMovementRepository
        );
        verify(orderRepository, never()).save(any());
    }

    @Test
    void fulfillOrder_shouldRejectCancelledOrder() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        Order order = reservedOrder(
                100L,
                product,
                warehouse,
                3,
                new BigDecimal("25.00")
        );
        order.cancel();

        when(orderRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(order));

        // Act & Assert
        assertThrows(
                IllegalStateException.class,
                () -> orderService.fulfillOrder(100L)
        );

        verifyNoInteractions(
                inventoryRepository,
                inventoryMovementRepository
        );
        verify(orderRepository, never()).save(any());
    }

    @Test
    void fulfillOrder_shouldThrowExceptionWhenInventoryDoesNotExist() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        Order order = reservedOrder(
                100L,
                product,
                warehouse,
                3,
                new BigDecimal("25.00")
        );

        when(orderRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(order));
        when(inventoryRepository.findByProductIdAndWarehouseId(10L, 20L))
                .thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(
                ResourceNotFoundException.class,
                () -> orderService.fulfillOrder(100L)
        );

        verify(inventoryRepository, never())
                .dispatchStock(anyLong(), anyInt());
        verifyNoInteractions(inventoryMovementRepository);
        verify(orderRepository, never()).save(any());
    }

    @Test
    void fulfillOrder_shouldThrowExceptionWhenStockCannotBeDispatched() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        Order order = reservedOrder(
                100L,
                product,
                warehouse,
                3,
                new BigDecimal("25.00")
        );
        Inventory inventory = inventory(1L, product, warehouse, 15, 3);

        when(orderRepository.findByIdForUpdate(100L))
                .thenReturn(Optional.of(order));
        when(inventoryRepository.findByProductIdAndWarehouseId(10L, 20L))
                .thenReturn(Optional.of(inventory));
        when(inventoryRepository.dispatchStock(1L, 3))
                .thenReturn(0);

        // Act & Assert
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> orderService.fulfillOrder(100L)
        );

        assertTrue(exception.getMessage().contains("Could not dispatch stock"));
        verify(inventoryRepository).dispatchStock(1L, 3);
        verifyNoInteractions(inventoryMovementRepository);
        verify(orderRepository, never()).save(any());
    }

    @Test
    void createOrder_withIdempotencyKey_shouldReturnExistingOrderWithoutReservingStockAgain() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        Order existingOrder = reservedOrder(
                100L,
                product,
                warehouse,
                3,
                new BigDecimal("25.00")
        );
        existingOrder.setIdempotencyKey("order-001");

        CreateOrderRequest request = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(10L, 20L, 3)
        ));
        existingOrder.setRequestHash(OrderRequestFingerprint.compute(request));

        when(orderRepository.acquireIdempotencyLock("order-001"))
                .thenReturn(1);
        when(orderRepository.findWithItemsByIdempotencyKey("order-001"))
                .thenReturn(Optional.of(existingOrder));

        // Act
        Order result = orderService.createOrder(request, "  order-001  ");

        // Assert
        assertSame(existingOrder, result);
        verify(orderRepository).acquireIdempotencyLock("order-001");
        verify(orderRepository).findWithItemsByIdempotencyKey("order-001");
        verifyNoInteractions(
                inventoryRepository,
                inventoryMovementRepository,
                productRepository,
                warehouseRepository
        );
        verify(orderRepository, never()).save(any());
    }

    @Test
    void createOrder_withIdempotencyKeyAndDifferentPayload_shouldThrowConflict() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        Order existingOrder = reservedOrder(
                100L,
                product,
                warehouse,
                3,
                new BigDecimal("25.00")
        );
        existingOrder.setIdempotencyKey("order-001");
        existingOrder.setRequestHash(OrderRequestFingerprint.compute(
                new CreateOrderRequest(List.of(
                        new CreateOrderItemRequest(10L, 20L, 3)
                ))
        ));

        CreateOrderRequest differentRequest = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(10L, 20L, 2)
        ));

        when(orderRepository.acquireIdempotencyLock("order-001"))
                .thenReturn(1);
        when(orderRepository.findWithItemsByIdempotencyKey("order-001"))
                .thenReturn(Optional.of(existingOrder));

        // Act & Assert
        assertThrows(
                IdempotencyConflictException.class,
                () -> orderService.createOrder(differentRequest, "order-001")
        );

        verifyNoInteractions(
                inventoryRepository,
                inventoryMovementRepository,
                productRepository,
                warehouseRepository
        );
        verify(orderRepository, never()).save(any());
    }

    @Test
    void createOrder_withIdempotencyKey_shouldIgnoreItemOrderWhenComparingPayload() {
        // Arrange
        CreateOrderRequest originalRequest = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(10L, 20L, 1),
                new CreateOrderItemRequest(11L, 21L, 2)
        ));
        CreateOrderRequest reorderedRequest = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(11L, 21L, 2),
                new CreateOrderItemRequest(10L, 20L, 1)
        ));
        Order existingOrder = new Order();
        ReflectionTestUtils.setField(existingOrder, "id", 100L);
        existingOrder.setIdempotencyKey("order-003");
        existingOrder.setRequestHash(
                OrderRequestFingerprint.compute(originalRequest)
        );

        when(orderRepository.acquireIdempotencyLock("order-003"))
                .thenReturn(1);
        when(orderRepository.findWithItemsByIdempotencyKey("order-003"))
                .thenReturn(Optional.of(existingOrder));

        // Act
        Order result = orderService.createOrder(reorderedRequest, "order-003");

        // Assert
        assertSame(existingOrder, result);
        verifyNoInteractions(
                inventoryRepository,
                inventoryMovementRepository,
                productRepository,
                warehouseRepository
        );
        verify(orderRepository, never()).save(any());
    }

    @Test
    void createOrder_withNewIdempotencyKey_shouldPersistNormalizedKey() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        Inventory inventory = inventory(1L, product, warehouse, 15, 5);
        Inventory updatedInventory = inventory(1L, product, warehouse, 15, 8);

        CreateOrderRequest request = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(10L, 20L, 3)
        ));

        when(orderRepository.acquireIdempotencyLock("order-002"))
                .thenReturn(1);
        when(orderRepository.findWithItemsByIdempotencyKey("order-002"))
                .thenReturn(Optional.empty());
        when(productRepository.findById(10L))
                .thenReturn(Optional.of(product));
        when(warehouseRepository.findById(20L))
                .thenReturn(Optional.of(warehouse));
        when(inventoryRepository.findByProductIdAndWarehouseId(10L, 20L))
                .thenReturn(Optional.of(inventory), Optional.of(updatedInventory));
        when(inventoryRepository.reserveStock(1L, 3))
                .thenReturn(1);
        when(orderRepository.save(any(Order.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        Order result = orderService.createOrder(request, "  order-002  ");

        // Assert
        assertEquals("order-002", result.getIdempotencyKey());
        assertEquals(
                OrderRequestFingerprint.compute(request),
                result.getRequestHash()
        );
        verify(orderRepository).acquireIdempotencyLock("order-002");
        verify(inventoryRepository).reserveStock(1L, 3);
    }

    @Test
    void createOrder_shouldRejectIdempotencyKeyLongerThan255Characters() {
        // Arrange
        CreateOrderRequest request = new CreateOrderRequest(List.of(
                new CreateOrderItemRequest(10L, 20L, 1)
        ));
        String tooLongKey = "k".repeat(256);

        // Act & Assert
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> orderService.createOrder(request, tooLongKey)
        );

        assertTrue(exception.getMessage().contains("255"));
        verifyNoInteractions(
                orderRepository,
                inventoryRepository,
                inventoryMovementRepository,
                productRepository,
                warehouseRepository
        );
    }

    @Test
    void getOrderById_shouldReturnMappedOrder() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        Order order = reservedOrder(
                100L,
                product,
                warehouse,
                3,
                new BigDecimal("25.00")
        );

        when(orderRepository.findWithItemsById(100L))
                .thenReturn(Optional.of(order));

        // Act
        OrderResponse response = orderService.getOrderById(100L);

        // Assert
        assertEquals(100L, response.id());
        assertEquals(OrderStatus.RESERVED, response.status());
        assertEquals(new BigDecimal("75.00"), response.totalAmount());
        assertEquals(1, response.items().size());
        assertEquals(10L, response.items().getFirst().productId());
        assertEquals("Product 10", response.items().getFirst().productName());
        assertEquals(20L, response.items().getFirst().warehouseId());
        assertEquals("Warehouse 20", response.items().getFirst().warehouseName());
        assertEquals(3, response.items().getFirst().quantity());
        assertEquals(new BigDecimal("25.00"), response.items().getFirst().unitPrice());
        assertEquals(new BigDecimal("75.00"), response.items().getFirst().subtotal());
    }

    @Test
    void getOrderById_shouldThrowWhenOrderDoesNotExist() {
        // Arrange
        when(orderRepository.findWithItemsById(999L))
                .thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(
                ResourceNotFoundException.class,
                () -> orderService.getOrderById(999L)
        );
    }

    @Test
    void getOrders_shouldReturnPageResponseAndPassFilterToRepository() {
        // Arrange
        Product product = product(10L, new BigDecimal("25.00"));
        Warehouse warehouse = warehouse(20L);
        Order order = reservedOrder(
                100L,
                product,
                warehouse,
                2,
                new BigDecimal("25.00")
        );
        PageRequest pageable = PageRequest.of(0, 20);

        when(orderRepository.findAllByStatus(OrderStatus.RESERVED, pageable))
                .thenReturn(new PageImpl<>(List.of(order), pageable, 1));

        // Act
        PageResponse<OrderResponse> response = orderService.getOrders(
                OrderStatus.RESERVED,
                pageable
        );

        // Assert
        assertEquals(1, response.content().size());
        assertEquals(100L, response.content().getFirst().id());
        assertEquals(0, response.page());
        assertEquals(20, response.size());
        assertEquals(1, response.totalElements());
        assertEquals(1, response.totalPages());
        assertTrue(response.first());
        assertTrue(response.last());
        verify(orderRepository)
                .findAllByStatus(OrderStatus.RESERVED, pageable);
        verify(orderRepository, never()).findAll(pageable);
    }

}
