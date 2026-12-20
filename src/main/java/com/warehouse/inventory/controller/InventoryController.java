package com.warehouse.inventory.controller;

import com.warehouse.common.dto.PageResponse;
import com.warehouse.inventory.dto.InventoryAdjustmentRequest;
import com.warehouse.inventory.dto.InventoryMovementResponse;
import com.warehouse.inventory.dto.InventoryRequest;
import com.warehouse.inventory.dto.InventoryResponse;
import com.warehouse.inventory.entity.Inventory;
import com.warehouse.inventory.entity.InventoryMovementType;
import com.warehouse.inventory.service.InventoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@Tag(name = "Inventory", description = "Stock levels, adjustments, and movement history")
public class InventoryController {

    private final InventoryService inventoryService;

    public InventoryController(InventoryService inventoryService) {
        this.inventoryService = inventoryService;
    }

    @PostMapping("/warehouses/{warehouseId}/inventory")
    @ResponseStatus(HttpStatus.CREATED)
    public InventoryResponse createInventory(
            @PathVariable Long warehouseId,
            @Valid @RequestBody InventoryRequest request
    ) {
        Inventory inventory = inventoryService.createInventory(
                request.productId(),
                warehouseId,
                request.onHand()
        );

        return toInventoryResponse(inventory);
    }

    @Operation(summary = "List inventory in a warehouse with pagination and optional product search")
    @GetMapping("/warehouses/{warehouseId}/inventory")
    public PageResponse<InventoryResponse> getInventoryByWarehouse(
            @PathVariable Long warehouseId,
            @RequestParam(required = false) String search,
            @PageableDefault(
                    size = 20,
                    sort = "id",
                    direction = Sort.Direction.ASC
            ) Pageable pageable
    ) {
        return PageResponse.from(
                inventoryService
                        .getInventoryByWarehouse(warehouseId, search, pageable)
                        .map(this::toInventoryResponse)
        );
    }

    @Operation(summary = "List inventory for a product with pagination and optional warehouse search")
    @GetMapping("/inventory/{productId}")
    public PageResponse<InventoryResponse> getInventoryByProduct(
            @PathVariable Long productId,
            @RequestParam(required = false) String search,
            @PageableDefault(
                    size = 20,
                    sort = "id",
                    direction = Sort.Direction.ASC
            ) Pageable pageable
    ) {
        return PageResponse.from(
                inventoryService
                        .getInventoryByProduct(productId, search, pageable)
                        .map(this::toInventoryResponse)
        );
    }

    @PostMapping("/inventory/adjustments")
    @ResponseStatus(HttpStatus.OK)
    public InventoryResponse adjustInventory(
            @Valid @RequestBody InventoryAdjustmentRequest request
    ) {
        Inventory inventory = inventoryService.adjustInventory(request);
        return toInventoryResponse(inventory);
    }

    @Operation(summary = "List inventory movements with pagination and optional type filter")
    @GetMapping("/inventory/{inventoryId}/movements")
    public PageResponse<InventoryMovementResponse> getInventoryMovements(
            @PathVariable Long inventoryId,
            @RequestParam(required = false) InventoryMovementType movementType,
            @PageableDefault(
                    size = 20,
                    sort = "createdAt",
                    direction = Sort.Direction.DESC
            ) Pageable pageable
    ) {
        return inventoryService.getInventoryMovements(
                inventoryId,
                movementType,
                pageable
        );
    }

    private InventoryResponse toInventoryResponse(Inventory inventory) {
        return new InventoryResponse(
                inventory.getId(),
                inventory.getProduct().getId(),
                inventory.getProduct().getName(),
                inventory.getWarehouse().getId(),
                inventory.getWarehouse().getName(),
                inventory.getOnHand(),
                inventory.getReserved(),
                inventory.getAvailable()
        );
    }
}
