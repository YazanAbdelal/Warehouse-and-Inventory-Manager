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
import com.warehouse.inventory.repository.InventoryMovementRepository;
import com.warehouse.inventory.dto.InventoryAdjustmentRequest;
import com.warehouse.inventory.entity.InventoryMovement;
import com.warehouse.inventory.entity.InventoryMovementType;
import com.warehouse.common.exception.ResourceNotFoundException;
import com.warehouse.inventory.dto.InventoryMovementResponse;

import java.util.List;

@Service
public class InventoryService {

    private final InventoryRepository inventoryRepository;
    private final ProductRepository productRepository;
    private final WarehouseRepository warehouseRepository;
    private final InventoryMovementRepository inventoryMovementRepository;

    public InventoryService(
            InventoryRepository inventoryRepository,
            ProductRepository productRepository,
            WarehouseRepository warehouseRepository,
            InventoryMovementRepository inventoryMovementRepository
    ) {
        this.inventoryRepository = inventoryRepository;
        this.productRepository = productRepository;
        this.warehouseRepository = warehouseRepository;
        this.inventoryMovementRepository = inventoryMovementRepository;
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

    @Transactional
    public Inventory adjustInventory(InventoryAdjustmentRequest request) {

        if (request.quantityChange() == 0) {
            throw new IllegalArgumentException(
                    "Quantity change cannot be zero"
            );
        }

        Inventory inventory = inventoryRepository
                .findByProductIdAndWarehouseId(
                        request.productId(),
                        request.warehouseId()
                )
                .orElseThrow(() ->
                        new ResourceNotFoundException("Inventory record not found")
                );

        int updatedRows = inventoryRepository.adjustOnHand(
                inventory.getId(),
                request.quantityChange()
        );

        if (updatedRows == 0) {
            throw new IllegalArgumentException(
                    "Adjustment would reduce on-hand stock below reserved quantity"
            );
        }

        Inventory updatedInventory = inventoryRepository
                .findByProductIdAndWarehouseId(
                        request.productId(),
                        request.warehouseId()
                )
                .orElseThrow(() ->
                        new ResourceNotFoundException("Inventory record not found")
                );

        InventoryMovementType movementType =
                request.quantityChange() > 0
                        ? InventoryMovementType.STOCK_RECEIVED
                        : InventoryMovementType.STOCK_ADJUSTED;

        InventoryMovement movement = new InventoryMovement(
                updatedInventory,
                movementType,
                request.quantityChange(),
                0,
                request.reason()
        );

        inventoryMovementRepository.save(movement);

        return updatedInventory;
    }

    @Transactional(readOnly = true)
    public List<InventoryMovementResponse> getInventoryMovements(Long inventoryId) {

        if (!inventoryRepository.existsById(inventoryId)) {
            throw new ResourceNotFoundException("Inventory record not found");
        }

        return inventoryMovementRepository
                .findAllByInventoryIdOrderByCreatedAtDesc(inventoryId)
                .stream()
                .map(movement -> new InventoryMovementResponse(
                        movement.getId(),
                        movement.getInventory().getId(),
                        movement.getMovementType().name(),
                        movement.getOnHandChange(),
                        movement.getReservedChange(),
                        movement.getReason(),
                        movement.getCreatedAt()
                ))
                .toList();
    }

    @Transactional
    public Inventory releaseReservation(
            Long inventoryId,
            Integer quantity,
            String reason
    ) {
        if (quantity == null || quantity <= 0) {
            throw new IllegalArgumentException(
                    "Quantity must be greater than zero"
            );
        }

        Inventory inventory = inventoryRepository.findById(inventoryId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Inventory record not found")
                );

        int updatedRows = inventoryRepository.releaseReservation(
                inventoryId,
                quantity
        );

        if (updatedRows == 0) {
            throw new IllegalArgumentException(
                    "Cannot release more stock than currently reserved"
            );
        }

        Inventory updatedInventory = inventoryRepository.findById(inventoryId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Inventory record not found")
                );

        InventoryMovement movement = new InventoryMovement(
                updatedInventory,
                InventoryMovementType.RESERVATION_RELEASED,
                0,
                -quantity,
                reason
        );

        inventoryMovementRepository.save(movement);

        return updatedInventory;
    }

    @Transactional
    public Inventory dispatchStock(Long inventoryId, Integer quantity, String reason) {
        if (quantity == null || quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be greater than zero");
        }

        inventoryRepository.findById(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory record not found"));

        int updatedRows = inventoryRepository.dispatchStock(inventoryId, quantity);

        if (updatedRows == 0) {
            throw new IllegalArgumentException(
                    "Cannot dispatch more stock than currently reserved"
            );
        }

        Inventory updatedInventory = inventoryRepository.findById(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory record not found"));

        InventoryMovement movement = new InventoryMovement(
                updatedInventory,
                InventoryMovementType.STOCK_DISPATCHED,
                -quantity,
                -quantity,
                reason
        );

        inventoryMovementRepository.save(movement);

        return updatedInventory;
    }
}