package com.warehouse.inventory.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record InventoryAdjustmentRequest(

        @NotNull
        @Positive
        Long productId,

        @NotNull
        @Positive
        Long warehouseId,

        @NotNull
        Integer quantityChange,

        @NotBlank
        @Size(max = 255)
        String reason

) {
}