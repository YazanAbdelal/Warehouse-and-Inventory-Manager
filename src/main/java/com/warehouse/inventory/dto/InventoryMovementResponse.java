package com.warehouse.inventory.dto;

import java.time.LocalDateTime;

public record InventoryMovementResponse(
        Long id,
        Long inventoryId,
        String movementType,
        Integer onHandChange,
        Integer reservedChange,
        String reason,
        LocalDateTime createdAt
) {
}