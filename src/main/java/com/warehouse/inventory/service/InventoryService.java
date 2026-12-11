package com.warehouse.inventory.service;

import com.warehouse.inventory.entity.Inventory;
import com.warehouse.inventory.repository.InventoryRepository;
import com.warehouse.product.entity.Product;
import com.warehouse.product.repository.ProductRepository;
import com.warehouse.warehouse.entity.Warehouse;
import com.warehouse.warehouse.repository.WarehouseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.warehouse.common.exception.ResourceNotFoundException;
import com.warehouse.common.exception.DuplicateResourceException;

import java.util.List;

@Service
public class InventoryService {

    private final InventoryRepository inventoryRepository;
    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;

    public InventoryService(
            InventoryRepository inventoryRepository,
            ProductRepository productRepository,
            WarehouseRepository warehouseRepository
    ) {
        this.inventoryRepository = inventoryRepository;
        this.productRepository = productRepository;
        this.warehouseRepository = warehouseRepository;
    }

    @Transactional
    public Inventory createInventory(
            Long productId,
            Long warehouseId,
            Integer onHand
    ) {
        Product product = productRepository.findById(productId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Product not found")
                );

        Warehouse warehouse = warehouseRepository.findById(warehouseId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Warehouse not found")
                );

        if (inventoryRepository
                .findByProductIdAndWarehouseId(productId, warehouseId)
                .isPresent()) {
            throw new DuplicateResourceException(
                    "Inventory record already exists for this product and warehouse"
            );
        }

        Inventory inventory = new Inventory(product, warehouse, onHand);

        return inventoryRepository.save(inventory);
    }

    @Transactional(readOnly = true)
    public List<Inventory> getInventoryByWarehouse(Long warehouseId) {
        return inventoryRepository.findAllByWarehouseId(warehouseId);
    }

    @Transactional(readOnly = true)
    public List<Inventory> getInventoryByProduct(Long productId) {
        return inventoryRepository.findAllByProductId(productId);
    }
}