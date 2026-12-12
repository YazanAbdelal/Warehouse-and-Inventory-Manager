package com.warehouse.inventory.controller;

import com.warehouse.inventory.dto.InventoryRequest;
import com.warehouse.inventory.dto.InventoryResponse;
import com.warehouse.inventory.entity.Inventory;
import com.warehouse.inventory.service.InventoryService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import com.warehouse.inventory.dto.InventoryAdjustmentRequest;
import com.warehouse.inventory.dto.InventoryMovementResponse;

import java.util.List;

@RestController
@RequestMapping("/api")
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

    @GetMapping("/warehouses/{warehouseId}/inventory")
    public List<InventoryResponse> getInventoryByWarehouse(
            @PathVariable Long warehouseId
    ) {
        return inventoryService.getInventoryByWarehouse(warehouseId)
                .stream()
                .map(this::toInventoryResponse)
                .toList();
    }

    @GetMapping("/inventory/{productId}")
    public List<InventoryResponse> getInventoryByProduct(
            @PathVariable Long productId
    ) {
        return inventoryService.getInventoryByProduct(productId)
                .stream()
                .map(this::toInventoryResponse)
                .toList();
    }

    @PostMapping("/inventory/adjustments")
    @ResponseStatus(HttpStatus.OK)
    public InventoryResponse adjustInventory(
            @Valid @RequestBody InventoryAdjustmentRequest request
    ) {
        Inventory inventory = inventoryService.adjustInventory(request);
        return toInventoryResponse(inventory);
    }

    @GetMapping("/inventory/{inventoryId}/movements")
    public List<InventoryMovementResponse> getInventoryMovements(
            @PathVariable Long inventoryId
    ) {
        return inventoryService.getInventoryMovements(inventoryId);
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