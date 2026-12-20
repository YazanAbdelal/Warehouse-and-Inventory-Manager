package com.warehouse;

import com.warehouse.common.dto.PageResponse;
import com.warehouse.common.exception.ResourceNotFoundException;
import com.warehouse.inventory.dto.InventoryMovementResponse;
import com.warehouse.inventory.entity.Inventory;
import com.warehouse.inventory.entity.InventoryMovement;
import com.warehouse.inventory.entity.InventoryMovementType;
import com.warehouse.inventory.repository.InventoryMovementRepository;
import com.warehouse.inventory.repository.InventoryRepository;
import com.warehouse.inventory.service.InventoryService;
import com.warehouse.product.entity.Product;
import com.warehouse.product.repository.ProductRepository;
import com.warehouse.product.service.ProductService;
import com.warehouse.warehouse.entity.Warehouse;
import com.warehouse.warehouse.repository.WarehouseRepository;
import com.warehouse.warehouse.service.WarehouseService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@Testcontainers
class CatalogListingIntegrationTest {

    @Autowired
    private ProductService productService;

    @Autowired
    private WarehouseService warehouseService;

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private InventoryMovementRepository inventoryMovementRepository;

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
        inventoryMovementRepository.deleteAll();
        inventoryRepository.deleteAll();
        productRepository.deleteAll();
        warehouseRepository.deleteAll();
    }

    private Product saveProduct(String sku, String name, String price) {
        return productRepository.saveAndFlush(new Product(
                sku,
                name,
                "Listing test product",
                new BigDecimal(price)
        ));
    }

    private Warehouse saveWarehouse(String name, String location) {
        return warehouseRepository.saveAndFlush(
                new Warehouse(name, location)
        );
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

    @Test
    void productListing_shouldSearchBySkuOrNameAndPaginate() {
        // Arrange
        saveProduct("LAP-001", "Dell Laptop", "100.00");
        saveProduct("MOU-001", "Wireless Mouse", "20.00");
        saveProduct("LAP-002", "HP Laptop", "120.00");

        // Act
        var laptopPage = productService.getProducts(
                "laptop",
                PageRequest.of(0, 1, Sort.by("name"))
        );
        var skuPage = productService.getProducts("mou", PageRequest.of(0, 20));
        var allProducts = productService.getProducts(
                null,
                PageRequest.of(0, 2, Sort.by("name"))
        );

        // Assert
        assertEquals(2, laptopPage.getTotalElements());
        assertEquals(2, laptopPage.getTotalPages());
        assertEquals(1, laptopPage.getContent().size());
        assertEquals("Dell Laptop", laptopPage.getContent().getFirst().getName());
        assertTrue(laptopPage.isFirst());
        assertEquals(1, skuPage.getTotalElements());
        assertEquals("Wireless Mouse", skuPage.getContent().getFirst().getName());
        assertEquals(3, allProducts.getTotalElements());
        assertEquals(2, allProducts.getContent().size());
    }

    @Test
    void warehouseListing_shouldSearchByNameOrLocationAndPaginate() {
        // Arrange
        saveWarehouse("Haifa Main", "Haifa Port");
        saveWarehouse("Tel Aviv Hub", "Tel Aviv");
        saveWarehouse("Haifa North", "Northern Industrial Zone");

        // Act
        var haifaPage = warehouseService.getWarehouses(
                "HAIFA",
                PageRequest.of(0, 1, Sort.by("name"))
        );
        var locationPage = warehouseService.getWarehouses(
                "tel aviv",
                PageRequest.of(0, 20)
        );
        var allWarehouses = warehouseService.getWarehouses(
                " ",
                PageRequest.of(0, 20, Sort.by("name"))
        );

        // Assert
        assertEquals(2, haifaPage.getTotalElements());
        assertEquals(2, haifaPage.getTotalPages());
        assertEquals(1, haifaPage.getContent().size());
        assertEquals("Haifa Main", haifaPage.getContent().getFirst().getName());
        assertEquals(1, locationPage.getTotalElements());
        assertEquals("Tel Aviv Hub", locationPage.getContent().getFirst().getName());
        assertEquals(3, allWarehouses.getTotalElements());
        assertEquals("Haifa Main", allWarehouses.getContent().getFirst().getName());
    }

    @Test
    void inventoryListing_shouldSearchWithinWarehouseOrProductScope() {
        // Arrange
        Product laptop = saveProduct("LAP-100", "Business Laptop", "500.00");
        Product mouse = saveProduct("MOU-100", "Gaming Mouse", "50.00");
        Product keyboard = saveProduct("KEY-100", "Mechanical Keyboard", "80.00");

        Warehouse haifa = saveWarehouse("Haifa Warehouse", "Haifa");
        Warehouse telAviv = saveWarehouse("Tel Aviv Warehouse", "Tel Aviv");

        saveInventory(laptop, haifa, 10);
        saveInventory(mouse, haifa, 20);
        saveInventory(keyboard, haifa, 5);
        saveInventory(laptop, telAviv, 7);

        // Act
        var warehouseSearch = inventoryService.getInventoryByWarehouse(
                haifa.getId(),
                "lap",
                PageRequest.of(0, 20)
        );
        var warehousePage = inventoryService.getInventoryByWarehouse(
                haifa.getId(),
                null,
                PageRequest.of(0, 2, Sort.by("id"))
        );
        var productSearch = inventoryService.getInventoryByProduct(
                laptop.getId(),
                "haifa",
                PageRequest.of(0, 20)
        );
        var productPage = inventoryService.getInventoryByProduct(
                laptop.getId(),
                null,
                PageRequest.of(0, 20)
        );

        // Assert
        assertEquals(1, warehouseSearch.getTotalElements());
        assertEquals(
                laptop.getId(),
                warehouseSearch.getContent().getFirst().getProduct().getId()
        );
        assertEquals(3, warehousePage.getTotalElements());
        assertEquals(2, warehousePage.getContent().size());
        assertEquals(1, productSearch.getTotalElements());
        assertEquals(
                haifa.getId(),
                productSearch.getContent().getFirst().getWarehouse().getId()
        );
        assertEquals(2, productPage.getTotalElements());
    }

    @Test
    void inventoryMovements_shouldPaginateAndFilterByType() {
        // Arrange
        Product product = saveProduct("MOV-100", "Movement Product", "10.00");
        Warehouse warehouse = saveWarehouse("Movement Warehouse", "Haifa");
        Inventory inventory = saveInventory(product, warehouse, 10);

        inventoryMovementRepository.saveAndFlush(new InventoryMovement(
                inventory,
                InventoryMovementType.STOCK_RECEIVED,
                5,
                0,
                "Received 1"
        ));
        inventoryMovementRepository.saveAndFlush(new InventoryMovement(
                inventory,
                InventoryMovementType.STOCK_ADJUSTED,
                -2,
                0,
                "Adjusted"
        ));
        inventoryMovementRepository.saveAndFlush(new InventoryMovement(
                inventory,
                InventoryMovementType.STOCK_RECEIVED,
                3,
                0,
                "Received 2"
        ));

        // Act
        PageResponse<InventoryMovementResponse> page =
                inventoryService.getInventoryMovements(
                        inventory.getId(),
                        null,
                        PageRequest.of(
                                0,
                                2,
                                Sort.by(Sort.Direction.DESC, "createdAt")
                        )
                );
        PageResponse<InventoryMovementResponse> adjusted =
                inventoryService.getInventoryMovements(
                        inventory.getId(),
                        InventoryMovementType.STOCK_ADJUSTED,
                        PageRequest.of(0, 20)
                );

        // Assert
        assertEquals(3, page.totalElements());
        assertEquals(2, page.totalPages());
        assertEquals(2, page.content().size());
        assertEquals(1, adjusted.totalElements());
        assertEquals("STOCK_ADJUSTED", adjusted.content().getFirst().movementType());
        assertEquals("Adjusted", adjusted.content().getFirst().reason());

        assertThrows(
                ResourceNotFoundException.class,
                () -> inventoryService.getInventoryMovements(
                        inventory.getId() + 1000L,
                        null,
                        PageRequest.of(0, 20)
                )
        );
    }
}
