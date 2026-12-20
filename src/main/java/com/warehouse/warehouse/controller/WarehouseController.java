package com.warehouse.warehouse.controller;

import com.warehouse.common.dto.PageResponse;
import com.warehouse.common.exception.ResourceNotFoundException;
import com.warehouse.warehouse.dto.WarehouseRequest;
import com.warehouse.warehouse.dto.WarehouseResponse;
import com.warehouse.warehouse.dto.WarehouseUpdateRequest;
import com.warehouse.warehouse.entity.Warehouse;
import com.warehouse.warehouse.service.WarehouseService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/warehouses")
@Tag(name = "Warehouses", description = "Warehouse management operations")
public class WarehouseController {

    private final WarehouseService warehouseService;

    public WarehouseController(WarehouseService warehouseService) {
        this.warehouseService = warehouseService;
    }

    @Operation(summary = "List warehouses with pagination and optional search")
    @GetMapping
    public PageResponse<WarehouseResponse> getAllWarehouses(
            @RequestParam(required = false) String search,
            @PageableDefault(
                    size = 20,
                    sort = "name",
                    direction = Sort.Direction.ASC
            ) Pageable pageable
    ) {
        return PageResponse.from(
                warehouseService.getWarehouses(search, pageable)
                        .map(this::toWarehouseResponse)
        );
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WarehouseResponse createWarehouse(
            @Valid @RequestBody WarehouseRequest request
    ) {
        Warehouse warehouse = warehouseService.createWarehouse(request);
        return toWarehouseResponse(warehouse);
    }

    @GetMapping("/{id}")
    public WarehouseResponse getWarehouseById(@PathVariable Long id) {
        return warehouseService.getWarehouseById(id)
                .map(this::toWarehouseResponse)
                .orElseThrow(() -> warehouseNotFound(id));
    }

    @PatchMapping("/{id}")
    public WarehouseResponse updateWarehouse(
            @PathVariable Long id,
            @Valid @RequestBody WarehouseUpdateRequest request
    ) {
        return warehouseService.updateWarehouse(id, request)
                .map(this::toWarehouseResponse)
                .orElseThrow(() -> warehouseNotFound(id));
    }

    private ResourceNotFoundException warehouseNotFound(Long id) {
        return new ResourceNotFoundException(
                "Warehouse not found with id: " + id
        );
    }

    private WarehouseResponse toWarehouseResponse(Warehouse warehouse) {
        return new WarehouseResponse(
                warehouse.getId(),
                warehouse.getName(),
                warehouse.getLocation()
        );
    }
}
