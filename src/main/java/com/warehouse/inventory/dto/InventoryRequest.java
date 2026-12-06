package com.warehouse.inventory.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

public record InventoryRequest(

        @NotNull
        @Positive
        Long productId,

        @NotNull
        @PositiveOrZero
        Integer onHand

) {
}