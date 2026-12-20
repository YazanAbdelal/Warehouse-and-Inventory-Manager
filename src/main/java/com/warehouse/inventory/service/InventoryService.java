package com.warehouse.inventory.service;

import com.warehouse.common.dto.PageResponse;
import com.warehouse.common.exception.DuplicateResourceException;
import com.warehouse.common.exception.ResourceNotFoundException;
import com.warehouse.inventory.dto.InventoryAdjustmentRequest;
import com.warehouse.inventory.dto.InventoryMovementResponse;
import com.warehouse.inventory.entity.Inventory;
import com.warehouse.inventory.entity.InventoryMovement;
import com.warehouse.inventory.entity.InventoryMovementType;
import com.warehouse.inventory.repository.InventoryMovementRepository;
import com.warehouse.inventory.repository.InventoryRepository;
import com.warehouse.product.entity.Product;
import com.warehouse.product.repository.ProductRepository;
import com.warehouse.warehouse.entity.Warehouse;
import com.warehouse.warehouse.repository.WarehouseRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    public Page<Inventory> getInventoryByWarehouse(
            Long warehouseId,
            String search,
            Pageable pageable
    ) {
        if (search == null || search.isBlank()) {
            return inventoryRepository.findByWarehouseId(
                    warehouseId,
                    pageable
            );
        }

        return inventoryRepository.searchByWarehouseId(
                warehouseId,
                search.trim(),
                pageable
        );
    }

    @Transactional(readOnly = true)
    public Page<Inventory> getInventoryByProduct(
            Long productId,
            String search,
            Pageable pageable
    ) {
        if (search == null || search.isBlank()) {
            return inventoryRepository.findByProductId(
                    productId,
                    pageable
            );
        }

        return inventoryRepository.searchByProductId(
                productId,
                search.trim(),
                pageable
        );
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
    public PageResponse<InventoryMovementResponse> getInventoryMovements(
            Long inventoryId,
            InventoryMovementType movementType,
            Pageable pageable
    ) {
        if (!inventoryRepository.existsById(inventoryId)) {
            throw new ResourceNotFoundException("Inventory record not found");
        }

        Page<InventoryMovement> movements = movementType == null
                ? inventoryMovementRepository.findByInventoryId(
                        inventoryId,
                        pageable
                )
                : inventoryMovementRepository
                        .findByInventoryIdAndMovementType(
                                inventoryId,
                                movementType,
                                pageable
                        );

        return PageResponse.from(
                movements.map(this::toMovementResponse)
        );
    }

    private InventoryMovementResponse toMovementResponse(
            InventoryMovement movement
    ) {
        return new InventoryMovementResponse(
                movement.getId(),
                movement.getInventory().getId(),
                movement.getMovementType().name(),
                movement.getOnHandChange(),
                movement.getReservedChange(),
                movement.getReason(),
                movement.getCreatedAt()
        );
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
