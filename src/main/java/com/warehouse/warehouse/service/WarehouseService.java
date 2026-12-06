package com.warehouse.warehouse.service;

import com.warehouse.warehouse.dto.WarehouseRequest;
import com.warehouse.warehouse.entity.Warehouse;
import com.warehouse.warehouse.repository.WarehouseRepository;
import org.springframework.stereotype.Service;
import com.warehouse.warehouse.dto.WarehouseUpdateRequest;

import java.util.List;
import java.util.Optional;

@Service
public class WarehouseService {

    private final WarehouseRepository warehouseRepository;

    public WarehouseService(WarehouseRepository warehouseRepository) {
        this.warehouseRepository = warehouseRepository;
    }

    public List<Warehouse> getAllWarehouses() {
        return warehouseRepository.findAll();
    }

    public Warehouse createWarehouse(WarehouseRequest request) {
        Warehouse warehouse = new Warehouse(
                request.name(),
                request.location()
        );

        return warehouseRepository.save(warehouse);
    }

    public Optional<Warehouse> getWarehouseById(Long id) {
        return warehouseRepository.findById(id);
    }

    public Optional<Warehouse> updateWarehouse(
            Long id,
            WarehouseUpdateRequest request
    ) {
        Optional<Warehouse> optionalWarehouse = warehouseRepository.findById(id);

        if (optionalWarehouse.isEmpty()) {
            return Optional.empty();
        }

        Warehouse warehouse = optionalWarehouse.get();

        if (request.name() != null) {
            if (request.name().isBlank()) {
                throw new IllegalArgumentException("Warehouse name cannot be blank");
            }
            warehouse.setName(request.name());
        }

        if (request.location() != null) {
            if (request.location().isBlank()) {
                throw new IllegalArgumentException("Warehouse location cannot be blank");
            }
            warehouse.setLocation(request.location());
        }

        return Optional.of(warehouseRepository.save(warehouse));
    }
}