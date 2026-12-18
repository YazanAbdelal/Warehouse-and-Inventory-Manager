package com.warehouse.inventory.repository;

import com.warehouse.inventory.entity.Inventory;
import com.warehouse.product.entity.Product;
import com.warehouse.warehouse.entity.Warehouse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.springframework.beans.factory.annotation.Autowired;
import com.warehouse.product.repository.ProductRepository;
import com.warehouse.warehouse.repository.WarehouseRepository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

@DataJpaTest
@Testcontainers
class InventoryRepositoryIntegrationTest {

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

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

    @Test
    void adjustOnHand_shouldIncreaseStock() {
        // Arrange
        Product product = productRepository.saveAndFlush(
                new Product("TEST-SKU", "Test Product", "For integration test",
                        new BigDecimal("10.00"))
        );

        Warehouse warehouse = warehouseRepository.saveAndFlush(
                new Warehouse("Test Warehouse", "Test Location")
        );

        Inventory inventory = inventoryRepository.saveAndFlush(
                new Inventory(product, warehouse, 10)
        );

        inventory = inventoryRepository.saveAndFlush(inventory);

        // Act
        int updatedRows = inventoryRepository.adjustOnHand(
                inventory.getId(), 5
        );

        // Assert
        assertEquals(1, updatedRows);

        Inventory updatedInventory = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();

        assertEquals(15, updatedInventory.getOnHand());
    }

    @Test
    void adjustOnHand_shouldDecreaseStockWhenEnoughUnreservedStockExists() {
        Product product = productRepository.saveAndFlush(
                new Product("TEST-SKU-2", "Test Product 2", "For integration test",
                        new BigDecimal("20.00"))
        );

        Warehouse warehouse = warehouseRepository.saveAndFlush(
                new Warehouse("Test Warehouse 2", "Test Location")
        );

        Inventory inventory = new Inventory(product, warehouse, 20);
        inventory.setReserved(8);
        inventory = inventoryRepository.saveAndFlush(inventory);

        int updatedRows = inventoryRepository.adjustOnHand(
                inventory.getId(), -5
        );

        assertEquals(1, updatedRows);

        Inventory updatedInventory = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();

        assertEquals(15, updatedInventory.getOnHand());
        assertEquals(8, updatedInventory.getReserved());
        assertEquals(7, updatedInventory.getAvailable());
    }

    @Test
    void adjustOnHand_shouldNotDecreaseStockBelowReservedQuantity() {
        Product product = productRepository.saveAndFlush(
                new Product("TEST-SKU-3", "Test Product 3", "For integration test",
                        new BigDecimal("30.00"))
        );

        Warehouse warehouse = warehouseRepository.saveAndFlush(
                new Warehouse("Test Warehouse 3", "Test Location")
        );

        Inventory inventory = new Inventory(product, warehouse, 20);
        inventory.setReserved(8);
        inventory = inventoryRepository.saveAndFlush(inventory);

        int updatedRows = inventoryRepository.adjustOnHand(
                inventory.getId(), -13
        );

        assertEquals(0, updatedRows);

        Inventory unchangedInventory = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();

        assertEquals(20, unchangedInventory.getOnHand());
        assertEquals(8, unchangedInventory.getReserved());
    }

    @Test
    void reserveStock_shouldReserveAvailableStock() {
        Product product = productRepository.saveAndFlush(
                new Product("TEST-SKU-4", "Test Product 4", "For integration test",
                        new BigDecimal("40.00"))
        );

        Warehouse warehouse = warehouseRepository.saveAndFlush(
                new Warehouse("Test Warehouse 4", "Test Location")
        );

        Inventory inventory = new Inventory(product, warehouse, 20);
        inventory.setReserved(5);
        inventory = inventoryRepository.saveAndFlush(inventory);

        int updatedRows = inventoryRepository.reserveStock(
                inventory.getId(), 10
        );

        assertEquals(1, updatedRows);

        Inventory updatedInventory = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();

        assertEquals(20, updatedInventory.getOnHand());
        assertEquals(15, updatedInventory.getReserved());
        assertEquals(5, updatedInventory.getAvailable());
    }

    @Test
    void reserveStock_shouldNotReserveMoreThanAvailableStock() {
        Product product = productRepository.saveAndFlush(
                new Product("TEST-SKU-5", "Test Product 5", "For integration test",
                        new BigDecimal("50.00"))
        );

        Warehouse warehouse = warehouseRepository.saveAndFlush(
                new Warehouse("Test Warehouse 5", "Test Location")
        );

        Inventory inventory = new Inventory(product, warehouse, 20);
        inventory.setReserved(15);
        inventory = inventoryRepository.saveAndFlush(inventory);

        int updatedRows = inventoryRepository.reserveStock(
                inventory.getId(), 6
        );

        assertEquals(0, updatedRows);

        Inventory unchangedInventory = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();

        assertEquals(20, unchangedInventory.getOnHand());
        assertEquals(15, unchangedInventory.getReserved());
        assertEquals(5, unchangedInventory.getAvailable());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void reserveStock_shouldPreventConcurrentOverReservation() throws Exception {

        // Arrange: create the initial data
        Product product = productRepository.save(
                new Product("CONCURRENT-SKU", "Concurrent Product", null, new BigDecimal("10.00"))
        );

        Warehouse warehouse = warehouseRepository.save(
                new Warehouse("Concurrent Warehouse", "Haifa")
        );

        Inventory inventory = inventoryRepository.save(
                new Inventory(product, warehouse, 1)
        );

        Long inventoryId = inventory.getId();

        // Arrange: prepare two independent transactions
        TransactionTemplate transactionTemplate =
                new TransactionTemplate(transactionManager);

        transactionTemplate.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );

        ExecutorService executor = Executors.newFixedThreadPool(2);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {
            // Act: submit two concurrent reservation attempts
            Future<Integer> resultA = executor.submit(() -> {
                ready.countDown();
                start.await();

                return transactionTemplate.execute(status ->
                        inventoryRepository.reserveStock(inventoryId, 1)
                );
            });

            Future<Integer> resultB = executor.submit(() -> {
                ready.countDown();
                start.await();

                return transactionTemplate.execute(status ->
                        inventoryRepository.reserveStock(inventoryId, 1)
                );
            });

            // Wait until both threads are ready
            assertTrue(ready.await(5, TimeUnit.SECONDS));

            // Release both threads at approximately the same time
            start.countDown();

            int rowsUpdatedA = resultA.get(10, TimeUnit.SECONDS);
            int rowsUpdatedB = resultB.get(10, TimeUnit.SECONDS);

            // Assert: exactly one reservation should succeed
            assertEquals(1, rowsUpdatedA + rowsUpdatedB);

            // Assert: final inventory state
            Inventory updatedInventory =
                    inventoryRepository.findById(inventoryId).orElseThrow();

            assertEquals(1, updatedInventory.getOnHand());
            assertEquals(1, updatedInventory.getReserved());
            assertEquals(0, updatedInventory.getAvailable());

        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void reserveStock_shouldRejectZeroQuantity() {
        // Arrange
        Product product = productRepository.save(
                new Product("TEST-SKU-6", "Test Product 6", null, new BigDecimal("10.00"))
        );

        Warehouse warehouse = warehouseRepository.save(
                new Warehouse("Test Warehouse 6", "Haifa")
        );

        Inventory inventory = inventoryRepository.save(
                new Inventory(product, warehouse, 10)
        );

        // Act
        int rowsUpdated = inventoryRepository.reserveStock(
                inventory.getId(), 0
        );

        // Assert
        assertEquals(0, rowsUpdated);

        Inventory updated = inventoryRepository.findById(inventory.getId()).orElseThrow();

        assertEquals(10, updated.getOnHand());
        assertEquals(0, updated.getReserved());
    }

    @Test
    void reserveStock_shouldRejectNegativeQuantity() {
        // Arrange
        Product product = productRepository.save(
                new Product("TEST-SKU-7", "Test Product 7", null, new BigDecimal("10.00"))
        );

        Warehouse warehouse = warehouseRepository.save(
                new Warehouse("Test Warehouse 7", "Haifa")
        );

        Inventory inventory = inventoryRepository.save(
                new Inventory(product, warehouse, 10)
        );

        // Act
        int rowsUpdated = inventoryRepository.reserveStock(
                inventory.getId(), -5
        );

        // Assert
        assertEquals(0, rowsUpdated);

        Inventory updated = inventoryRepository.findById(inventory.getId()).orElseThrow();

        assertEquals(10, updated.getOnHand());
        assertEquals(0, updated.getReserved());
    }

    @Test
    void releaseReservation_shouldReleaseReservedStock() {
        Product product = productRepository.save(
                new Product("TEST-SKU-8", "Test Product 8", null, new BigDecimal("10.00"))
        );

        Warehouse warehouse = warehouseRepository.save(
                new Warehouse("Test Warehouse 8", "Haifa")
        );

        Inventory inventory = inventoryRepository.save(
                new Inventory(product, warehouse, 10)
        );

        inventory.setReserved(7);
        inventoryRepository.saveAndFlush(inventory);

        int rowsUpdated = inventoryRepository.releaseReservation(
                inventory.getId(), 4
        );

        assertEquals(1, rowsUpdated);

        Inventory updated = inventoryRepository.findById(inventory.getId()).orElseThrow();

        assertEquals(10, updated.getOnHand());
        assertEquals(3, updated.getReserved());
        assertEquals(7, updated.getAvailable());
    }

    @Test
    void releaseReservation_shouldNotReleaseMoreThanReserved() {
        Product product = productRepository.save(
                new Product("TEST-SKU-9", "Test Product 9", null, new BigDecimal("10.00"))
        );

        Warehouse warehouse = warehouseRepository.save(
                new Warehouse("Test Warehouse 9", "Haifa")
        );

        Inventory inventory = inventoryRepository.save(
                new Inventory(product, warehouse, 10)
        );

        inventory.setReserved(3);
        inventoryRepository.saveAndFlush(inventory);

        int rowsUpdated = inventoryRepository.releaseReservation(
                inventory.getId(), 4
        );

        assertEquals(0, rowsUpdated);

        Inventory updated = inventoryRepository.findById(inventory.getId()).orElseThrow();

        assertEquals(10, updated.getOnHand());
        assertEquals(3, updated.getReserved());
    }

    @Test
    void releaseReservation_shouldRejectNegativeQuantity() {
        Product product = productRepository.save(
                new Product("TEST-SKU-10", "Test Product 10", null, new BigDecimal("10.00"))
        );

        Warehouse warehouse = warehouseRepository.save(
                new Warehouse("Test Warehouse 10", "Haifa")
        );

        Inventory inventory = inventoryRepository.save(
                new Inventory(product, warehouse, 10)
        );

        inventory.setReserved(3);
        inventoryRepository.saveAndFlush(inventory);

        int rowsUpdated = inventoryRepository.releaseReservation(
                inventory.getId(), -2
        );

        assertEquals(0, rowsUpdated);

        Inventory updated = inventoryRepository.findById(inventory.getId()).orElseThrow();

        assertEquals(10, updated.getOnHand());
        assertEquals(3, updated.getReserved());
    }

    @Test
    void dispatchStock_shouldDecreaseOnHandAndReservedStock() {
        // Arrange
        Product product = productRepository.save(
                new Product("TEST-SKU-11", "Test Product 11", null,
                        new BigDecimal("10.00"))
        );

        Warehouse warehouse = warehouseRepository.save(
                new Warehouse("Test Warehouse 11", "Haifa")
        );

        Inventory inventory = new Inventory(product, warehouse, 15);
        inventory.setReserved(5);

        inventory = inventoryRepository.saveAndFlush(inventory);

        // Act
        int rowsUpdated = inventoryRepository.dispatchStock(
                inventory.getId(), 3
        );

        // Assert
        assertEquals(1, rowsUpdated);

        Inventory updated = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();

        assertEquals(12, updated.getOnHand());
        assertEquals(2, updated.getReserved());
        assertEquals(10, updated.getAvailable());
    }

    @Test
    void dispatchStock_shouldNotDispatchMoreThanReserved() {
        // Arrange
        Product product = productRepository.save(
                new Product("TEST-SKU-12", "Test Product 12", null,
                        new BigDecimal("10.00"))
        );

        Warehouse warehouse = warehouseRepository.save(
                new Warehouse("Test Warehouse 12", "Haifa")
        );

        Inventory inventory = new Inventory(product, warehouse, 15);
        inventory.setReserved(3);

        inventory = inventoryRepository.saveAndFlush(inventory);

        // Act
        int rowsUpdated = inventoryRepository.dispatchStock(
                inventory.getId(), 4
        );

        // Assert
        assertEquals(0, rowsUpdated);

        Inventory updated = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();

        assertEquals(15, updated.getOnHand());
        assertEquals(3, updated.getReserved());
        assertEquals(12, updated.getAvailable());
    }

    @Test
    void dispatchStock_shouldRejectZeroQuantity() {
        // Arrange
        Product product = productRepository.save(
                new Product("TEST-SKU-13", "Test Product 13", null,
                        new BigDecimal("10.00"))
        );

        Warehouse warehouse = warehouseRepository.save(
                new Warehouse("Test Warehouse 13", "Haifa")
        );

        Inventory inventory = new Inventory(product, warehouse, 10);
        inventory.setReserved(5);

        inventory = inventoryRepository.saveAndFlush(inventory);

        // Act
        int rowsUpdated = inventoryRepository.dispatchStock(
                inventory.getId(), 0
        );

        // Assert
        assertEquals(0, rowsUpdated);

        Inventory updated = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();

        assertEquals(10, updated.getOnHand());
        assertEquals(5, updated.getReserved());
    }

    @Test
    void dispatchStock_shouldRejectNegativeQuantity() {
        // Arrange
        Product product = productRepository.save(
                new Product("TEST-SKU-14", "Test Product 14", null,
                        new BigDecimal("10.00"))
        );

        Warehouse warehouse = warehouseRepository.save(
                new Warehouse("Test Warehouse 14", "Haifa")
        );

        Inventory inventory = new Inventory(product, warehouse, 10);
        inventory.setReserved(5);

        inventory = inventoryRepository.saveAndFlush(inventory);

        // Act
        int rowsUpdated = inventoryRepository.dispatchStock(
                inventory.getId(), -2
        );

        // Assert
        assertEquals(0, rowsUpdated);

        Inventory updated = inventoryRepository
                .findById(inventory.getId())
                .orElseThrow();

        assertEquals(10, updated.getOnHand());
        assertEquals(5, updated.getReserved());
    }
}