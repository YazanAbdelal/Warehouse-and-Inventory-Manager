package com.warehouse.warehouse.dto;

import jakarta.validation.constraints.Size;

public record WarehouseUpdateRequest(

        @Size(max = 150)
        String name,

        @Size(max = 255)
        String location

) {
}