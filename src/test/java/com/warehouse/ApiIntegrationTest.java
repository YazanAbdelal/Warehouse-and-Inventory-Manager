package com.warehouse;

import com.warehouse.inventory.entity.Inventory;
import com.warehouse.inventory.repository.InventoryMovementRepository;
import com.warehouse.inventory.repository.InventoryRepository;
import com.warehouse.order.entity.Order;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private WarehouseRepository warehouseRepository;

    @Autowired
    private InventoryRepository inventoryRepository;

    @Autowired
    private InventoryMovementRepository inventoryMovementRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OrderItemRepository orderItemRepository;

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

    private String orderJson(Long productId, Long warehouseId, int quantity) {
        return """
                {
                  "items": [
                    {
                      "productId": %d,
                      "warehouseId": %d,
                      "quantity": %d
                    }
                  ]
                }
                """.formatted(productId, warehouseId, quantity);
    }

    @Test
    void getProduct_whenMissing_returnsStandardNotFoundError() throws Exception {
        mockMvc.perform(get("/api/products/{id}", 999999L))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(
                        MediaType.APPLICATION_JSON
                ))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message")
                        .value("Product not found with id: 999999"))
                .andExpect(jsonPath("$.path").value("/api/products/999999"));
    }

    @Test
    void getWarehouse_whenMissing_returnsStandardNotFoundError() throws Exception {
        mockMvc.perform(get("/api/warehouses/{id}", 999999L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("Not Found"))
                .andExpect(jsonPath("$.message")
                        .value("Warehouse not found with id: 999999"))
                .andExpect(jsonPath("$.path").value("/api/warehouses/999999"));
    }

    @Test
    void createProduct_withInvalidPayload_returnsValidationErrors()
            throws Exception {
        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sku": "",
                                  "name": "",
                                  "price": -1
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("Request validation failed"))
                .andExpect(jsonPath("$.validationErrors.sku").exists())
                .andExpect(jsonPath("$.validationErrors.name").exists())
                .andExpect(jsonPath("$.validationErrors.price").exists());
    }

    @Test
    void getOrders_withInvalidStatus_returnsBadRequestWithAllowedValues()
            throws Exception {
        mockMvc.perform(get("/orders").param("status", "SHIPPED"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(
                        "Invalid value 'SHIPPED' for parameter 'status'. "
                                + "Allowed values: RESERVED, FULFILLED, CANCELLED"
                ));
    }

    @Test
    void getInventoryMovements_withInvalidMovementType_returnsBadRequest()
            throws Exception {
        mockMvc.perform(get("/api/inventory/{id}/movements", 1L)
                        .param("movementType", "UNKNOWN"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(
                        "Invalid value 'UNKNOWN' for parameter 'movementType'. "
                                + "Allowed values: STOCK_RECEIVED, STOCK_ADJUSTED, "
                                + "STOCK_RESERVED, RESERVATION_RELEASED, "
                                + "STOCK_DISPATCHED"
                ));
    }

    @Test
    void getProducts_withInvalidSortProperty_returnsBadRequest()
            throws Exception {
        mockMvc.perform(get("/api/products")
                        .param("sort", "doesNotExist,desc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message")
                        .value("Invalid sort property: doesNotExist"));
    }

    @Test
    void getProducts_withOversizedPage_capsPageSizeAt100() throws Exception {
        mockMvc.perform(get("/api/products")
                        .param("page", "0")
                        .param("size", "1000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.content").isArray());
    }

    @Test
    void getProducts_returnsPageEnvelope() throws Exception {
        saveProduct("API-SKU-1", "API Product", "10.00");

        mockMvc.perform(get("/api/products")
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.content[0].sku").value("API-SKU-1"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.totalPages").value(1))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(true));
    }

    @Test
    void createOrder_withMalformedJson_returnsBadRequest() throws Exception {
        mockMvc.perform(post("/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message")
                        .value("Malformed or unreadable JSON request"));
    }

    @Test
    void createOrder_withTooLongIdempotencyKey_returnsBadRequest()
            throws Exception {
        mockMvc.perform(post("/orders")
                        .header("Idempotency-Key", "k".repeat(256))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(1L, 1L, 1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(
                        "Idempotency-Key must not exceed 255 characters"
                ));
    }

    @Test
    void createOrder_withSameIdempotencyKeyAndPayload_returnsSameOrder()
            throws Exception {
        Product product = saveProduct("API-ORD-1", "API Order Item", "25.00");
        Warehouse warehouse = saveWarehouse("API Warehouse 1", "Haifa");
        saveInventory(product, warehouse, 10);

        String key = "api-order-replay";
        String body = orderJson(product.getId(), warehouse.getId(), 2);

        mockMvc.perform(post("/orders")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("RESERVED"));

        Order firstOrder = orderRepository.findAll().getFirst();

        mockMvc.perform(post("/orders")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(firstOrder.getId()))
                .andExpect(jsonPath("$.status").value("RESERVED"));

        assertEquals(1, orderRepository.count());

        Inventory inventory = inventoryRepository
                .findByProductIdAndWarehouseId(
                        product.getId(),
                        warehouse.getId()
                )
                .orElseThrow();
        assertEquals(2, inventory.getReserved());
    }

    @Test
    void createOrder_withSameIdempotencyKeyAndDifferentPayload_returnsConflict()
            throws Exception {
        Product product = saveProduct("API-ORD-2", "API Conflict Item", "25.00");
        Warehouse warehouse = saveWarehouse("API Warehouse 2", "Haifa");
        saveInventory(product, warehouse, 10);

        String key = "api-order-conflict";

        mockMvc.perform(post("/orders")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(product.getId(), warehouse.getId(), 2)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/orders")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderJson(product.getId(), warehouse.getId(), 3)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Conflict"))
                .andExpect(jsonPath("$.message").value(
                        "Idempotency-Key was already used with a different request payload"
                ))
                .andExpect(jsonPath("$.path").value("/orders"));

        assertEquals(1, orderRepository.count());

        Inventory inventory = inventoryRepository
                .findByProductIdAndWarehouseId(
                        product.getId(),
                        warehouse.getId()
                )
                .orElseThrow();
        assertEquals(2, inventory.getReserved());
        assertEquals(8, inventory.getAvailable());
    }
}
