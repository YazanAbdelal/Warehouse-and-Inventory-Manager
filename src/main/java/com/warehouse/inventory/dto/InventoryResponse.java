package com.warehouse.inventory.dto;

public record InventoryResponse(
        Long id,
        Long productId,
        String productName,
        Long warehouseId,
        String warehouseName,
        Integer onHand,
        Integer reserved,
        Integer available
) {
}