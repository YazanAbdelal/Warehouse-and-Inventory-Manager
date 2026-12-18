package com.warehouse.inventory.service;

import com.warehouse.product.entity.Product;
import com.warehouse.warehouse.entity.Warehouse;

import java.math.BigDecimal;

import com.warehouse.inventory.repository.InventoryRepository;
import com.warehouse.inventory.repository.InventoryMovementRepository;
import com.warehouse.product.repository.ProductRepository;
import com.warehouse.warehouse.repository.WarehouseRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.warehouse.inventory.dto.InventoryAdjustmentRequest;
import com.warehouse.inventory.entity.Inventory;
import com.warehouse.inventory.entity.InventoryMovement;
import com.warehouse.inventory.entity.InventoryMovementType;
import com.warehouse.common.exception.ResourceNotFoundException;

import java.util.Optional;

import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

import org.mockito.ArgumentCaptor;

import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock
    private InventoryRepository inventoryRepository;

    @Mock
    private ProductRepository productRepository;

    @Mock
    private WarehouseRepository warehouseRepository;

    @Mock
    private InventoryMovementRepository inventoryMovementRepository;

    @InjectMocks
    private InventoryService inventoryService;

    @Test
    void adjustInventory_shouldIncreaseStockAndSaveMovement() {
        // Arrange
        InventoryAdjustmentRequest request =
                new InventoryAdjustmentRequest(
                        2L,
                        1L,
                        5,
                        "Received new stock"
                );

        Product product = new Product(
                "SKU-001",
                "Laptop",
                "Test product",
                new BigDecimal("100.00")
        );

        Warehouse warehouse = new Warehouse(
                "Main Warehouse",
                "Haifa"
        );

        Inventory inventory = new Inventory(
                product,
                warehouse,
                15
        );

        Inventory updatedInventory = new Inventory(
                product,
                warehouse,
                20
        );

        // Set IDs before defining Mockito stubs
        ReflectionTestUtils.setField(inventory, "id", 1L);
        ReflectionTestUtils.setField(updatedInventory, "id", 1L);

        // First lookup returns the original inventory.
        // Second lookup returns the updated inventory.
        when(inventoryRepository.findByProductIdAndWarehouseId(2L, 1L))
                .thenReturn(Optional.of(inventory), Optional.of(updatedInventory));

        when(inventoryRepository.adjustOnHand(1L, 5))
                .thenReturn(1);
        // Act

        Inventory result = inventoryService.adjustInventory(request);

        // Assert

        assertEquals(20, result.getOnHand());
        assertEquals(0, result.getReserved());
        assertEquals(20, result.getAvailable());

        verify(inventoryRepository).adjustOnHand(1L, 5);

        ArgumentCaptor<InventoryMovement> movementCaptor =
                ArgumentCaptor.forClass(InventoryMovement.class);

        verify(inventoryMovementRepository).save(movementCaptor.capture());

        InventoryMovement savedMovement = movementCaptor.getValue();

        assertEquals(InventoryMovementType.STOCK_RECEIVED, savedMovement.getMovementType());
        assertEquals(5, savedMovement.getOnHandChange());
        assertEquals(0, savedMovement.getReservedChange());
        assertEquals("Received new stock", savedMovement.getReason());
    }

    @Test
    void adjustInventory_shouldDecreaseStockAndSaveMovement() {
        // Arrange
        InventoryAdjustmentRequest request =
                new InventoryAdjustmentRequest(
                        2L,
                        1L,
                        -5,
                        "Damaged items"
                );

        Product product = new Product(
                "SKU-001",
                "Laptop",
                "Test product",
                new BigDecimal("100.00")
        );

        Warehouse warehouse = new Warehouse(
                "Main Warehouse",
                "Haifa"
        );

        Inventory inventory = new Inventory(product, warehouse, 15);
        Inventory updatedInventory = new Inventory(product, warehouse, 10);

        ReflectionTestUtils.setField(inventory, "id", 1L);
        ReflectionTestUtils.setField(updatedInventory, "id", 1L);

        when(inventoryRepository.findByProductIdAndWarehouseId(2L, 1L))
                .thenReturn(Optional.of(inventory), Optional.of(updatedInventory));

        when(inventoryRepository.adjustOnHand(1L, -5))
                .thenReturn(1);

        // Act
        Inventory result = inventoryService.adjustInventory(request);

        // Assert
        assertEquals(10, result.getOnHand());
        assertEquals(0, result.getReserved());
        assertEquals(10, result.getAvailable());

        verify(inventoryRepository).adjustOnHand(1L, -5);

        ArgumentCaptor<InventoryMovement> movementCaptor =
                ArgumentCaptor.forClass(InventoryMovement.class);

        verify(inventoryMovementRepository).save(movementCaptor.capture());

        InventoryMovement savedMovement = movementCaptor.getValue();

        assertEquals(InventoryMovementType.STOCK_ADJUSTED, savedMovement.getMovementType());
        assertEquals(-5, savedMovement.getOnHandChange());
        assertEquals(0, savedMovement.getReservedChange());
        assertEquals("Damaged items", savedMovement.getReason());
    }

    @Test
    void adjustInventory_shouldThrowExceptionWhenReducingBelowReservedStock() {
        // Arrange
        InventoryAdjustmentRequest request =
                new InventoryAdjustmentRequest(
                        2L,
                        1L,
                        -6,
                        "Damaged items"
                );

        Product product = new Product(
                "SKU-001",
                "Laptop",
                "Test product",
                new BigDecimal("100.00")
        );

        Warehouse warehouse = new Warehouse(
                "Main Warehouse",
                "Haifa"
        );

        Inventory inventory = new Inventory(product, warehouse, 15);
        inventory.setReserved(10);

        ReflectionTestUtils.setField(inventory, "id", 1L);

        when(inventoryRepository.findByProductIdAndWarehouseId(2L, 1L))
                .thenReturn(Optional.of(inventory));

        when(inventoryRepository.adjustOnHand(1L, -6))
                .thenReturn(0);

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> inventoryService.adjustInventory(request)
        );

        verify(inventoryRepository).adjustOnHand(1L, -6);

        verify(inventoryMovementRepository, never()).save(any());
    }

    @Test
    void releaseReservation_shouldReleaseReservedStockAndSaveMovement() {
        // Arrange
        Product product = new Product(
                "SKU-001",
                "Laptop",
                "Test product",
                new BigDecimal("100.00")
        );

        Warehouse warehouse = new Warehouse(
                "Main Warehouse",
                "Haifa"
        );

        Inventory inventory = new Inventory(product, warehouse, 15);
        inventory.setReserved(5);

        Inventory updatedInventory = new Inventory(product, warehouse, 15);
        updatedInventory.setReserved(2);

        ReflectionTestUtils.setField(inventory, "id", 1L);
        ReflectionTestUtils.setField(updatedInventory, "id", 1L);

        when(inventoryRepository.findById(1L))
                .thenReturn(Optional.of(inventory), Optional.of(updatedInventory));

        when(inventoryRepository.releaseReservation(1L, 3))
                .thenReturn(1);

        // Act
        Inventory result = inventoryService.releaseReservation(
                1L,
                3,
                "Order cancelled"
        );

        // Assert
        assertEquals(15, result.getOnHand());
        assertEquals(2, result.getReserved());
        assertEquals(13, result.getAvailable());

        verify(inventoryRepository).releaseReservation(1L, 3);

        ArgumentCaptor<InventoryMovement> movementCaptor =
                ArgumentCaptor.forClass(InventoryMovement.class);

        verify(inventoryMovementRepository).save(movementCaptor.capture());

        InventoryMovement savedMovement = movementCaptor.getValue();

        assertEquals(
                InventoryMovementType.RESERVATION_RELEASED,
                savedMovement.getMovementType()
        );
        assertEquals(0, savedMovement.getOnHandChange());
        assertEquals(-3, savedMovement.getReservedChange());
        assertEquals("Order cancelled", savedMovement.getReason());
    }

    @Test
    void releaseReservation_shouldThrowExceptionWhenReleasingMoreThanReserved() {
        // Arrange
        Inventory inventory = mock(Inventory.class);

        when(inventoryRepository.findById(1L))
                .thenReturn(Optional.of(inventory));

        when(inventoryRepository.releaseReservation(1L, 6))
                .thenReturn(0);

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> inventoryService.releaseReservation(
                        1L,
                        6,
                        "Order cancelled"
                )
        );

        verify(inventoryRepository).releaseReservation(1L, 6);

        verify(inventoryMovementRepository, never()).save(any());
    }

    @Test
    void releaseReservation_shouldRejectInvalidQuantities() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> inventoryService.releaseReservation(1L, null, "Test")
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> inventoryService.releaseReservation(1L, 0, "Test")
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> inventoryService.releaseReservation(1L, -3, "Test")
        );

        verifyNoInteractions(inventoryRepository);
        verifyNoInteractions(inventoryMovementRepository);
    }

    @Test
    void releaseReservation_shouldThrowExceptionWhenInventoryDoesNotExist() {
        // Arrange
        when(inventoryRepository.findById(1L))
                .thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(
                ResourceNotFoundException.class,
                () -> inventoryService.releaseReservation(
                        1L,
                        3,
                        "Order cancelled"
                )
        );

        verify(inventoryRepository).findById(1L);

        verify(inventoryRepository, never())
                .releaseReservation(anyLong(), anyInt());

        verifyNoInteractions(inventoryMovementRepository);
    }


    @Test
    void dispatchStock_shouldDispatchReservedStockAndSaveMovement() {
        // Arrange
        Product product = new Product(
                "SKU-001",
                "Laptop",
                "Test product",
                new BigDecimal("100.00")
        );

        Warehouse warehouse = new Warehouse(
                "Main Warehouse",
                "Haifa"
        );

        Inventory inventory = new Inventory(product, warehouse, 15);
        inventory.setReserved(5);

        Inventory updatedInventory = new Inventory(product, warehouse, 12);
        updatedInventory.setReserved(2);

        ReflectionTestUtils.setField(inventory, "id", 1L);
        ReflectionTestUtils.setField(updatedInventory, "id", 1L);

        when(inventoryRepository.findById(1L))
                .thenReturn(Optional.of(inventory), Optional.of(updatedInventory));

        when(inventoryRepository.dispatchStock(1L, 3))
                .thenReturn(1);

        // Act
        Inventory result = inventoryService.dispatchStock(
                1L,
                3,
                "Order fulfilled"
        );

        // Assert
        assertEquals(12, result.getOnHand());
        assertEquals(2, result.getReserved());
        assertEquals(10, result.getAvailable());

        verify(inventoryRepository).dispatchStock(1L, 3);

        ArgumentCaptor<InventoryMovement> movementCaptor =
                ArgumentCaptor.forClass(InventoryMovement.class);

        verify(inventoryMovementRepository).save(movementCaptor.capture());

        InventoryMovement savedMovement = movementCaptor.getValue();

        assertEquals(
                InventoryMovementType.STOCK_DISPATCHED,
                savedMovement.getMovementType()
        );
        assertEquals(-3, savedMovement.getOnHandChange());
        assertEquals(-3, savedMovement.getReservedChange());
        assertEquals("Order fulfilled", savedMovement.getReason());
    }

    @Test
    void dispatchStock_shouldThrowExceptionWhenDispatchingMoreThanReserved() {
        // Arrange
        Inventory inventory = mock(Inventory.class);

        when(inventoryRepository.findById(1L))
                .thenReturn(Optional.of(inventory));

        when(inventoryRepository.dispatchStock(1L, 6))
                .thenReturn(0);

        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> inventoryService.dispatchStock(
                        1L,
                        6,
                        "Order fulfilled"
                )
        );

        verify(inventoryRepository).dispatchStock(1L, 6);
        verify(inventoryMovementRepository, never()).save(any());
    }

    @Test
    void dispatchStock_shouldRejectInvalidQuantities() {
        // Act & Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> inventoryService.dispatchStock(1L, null, "Test")
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> inventoryService.dispatchStock(1L, 0, "Test")
        );

        assertThrows(
                IllegalArgumentException.class,
                () -> inventoryService.dispatchStock(1L, -3, "Test")
        );

        verifyNoInteractions(inventoryRepository);
        verifyNoInteractions(inventoryMovementRepository);
    }

    @Test
    void dispatchStock_shouldThrowExceptionWhenInventoryDoesNotExist() {
        // Arrange
        when(inventoryRepository.findById(1L))
                .thenReturn(Optional.empty());

        // Act & Assert
        assertThrows(
                ResourceNotFoundException.class,
                () -> inventoryService.dispatchStock(
                        1L,
                        3,
                        "Order fulfilled"
                )
        );

        verify(inventoryRepository).findById(1L);

        verify(inventoryRepository, never())
                .dispatchStock(anyLong(), anyInt());

        verifyNoInteractions(inventoryMovementRepository);
    }

}