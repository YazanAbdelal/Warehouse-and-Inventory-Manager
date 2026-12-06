package com.warehouse.inventory.repository;

import com.warehouse.inventory.entity.Inventory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;

import java.util.List;
import java.util.Optional;

public interface InventoryRepository extends JpaRepository<Inventory, Long> {
    Optional<Inventory> findByProductIdAndWarehouseId(
            Long productId,
            Long warehouseId
    );

    @EntityGraph(attributePaths = {"product", "warehouse"})
    List<Inventory> findAllByWarehouseId(Long warehouseId);

    @EntityGraph(attributePaths = {"product", "warehouse"})
    List<Inventory> findAllByProductId(Long productId);

}