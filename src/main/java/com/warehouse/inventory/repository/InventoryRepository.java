package com.warehouse.inventory.repository;

import com.warehouse.inventory.entity.Inventory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface InventoryRepository extends JpaRepository<Inventory, Long> {
    @EntityGraph(attributePaths = {"product", "warehouse"})
    Optional<Inventory> findByProductIdAndWarehouseId(
            Long productId,
            Long warehouseId
    );

    @EntityGraph(attributePaths = {"product", "warehouse"})
    Page<Inventory> findByWarehouseId(Long warehouseId, Pageable pageable);

    @EntityGraph(attributePaths = {"product", "warehouse"})
    @Query("""
            SELECT i FROM Inventory i
            WHERE i.warehouse.id = :warehouseId
              AND (
                    LOWER(i.product.sku) LIKE LOWER(CONCAT('%', :search, '%'))
                    OR LOWER(i.product.name) LIKE LOWER(CONCAT('%', :search, '%'))
              )
            """)
    Page<Inventory> searchByWarehouseId(
            @Param("warehouseId") Long warehouseId,
            @Param("search") String search,
            Pageable pageable
    );

    @EntityGraph(attributePaths = {"product", "warehouse"})
    Page<Inventory> findByProductId(Long productId, Pageable pageable);

    @EntityGraph(attributePaths = {"product", "warehouse"})
    @Query("""
            SELECT i FROM Inventory i
            WHERE i.product.id = :productId
              AND (
                    LOWER(i.warehouse.name) LIKE LOWER(CONCAT('%', :search, '%'))
                    OR LOWER(i.warehouse.location) LIKE LOWER(CONCAT('%', :search, '%'))
              )
            """)
    Page<Inventory> searchByProductId(
            @Param("productId") Long productId,
            @Param("search") String search,
            Pageable pageable
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Inventory i
            SET i.onHand = i.onHand + :quantityChange,
                i.version = i.version + 1
            WHERE i.id = :inventoryId
              AND i.onHand + :quantityChange >= i.reserved
            """)
    int adjustOnHand(
            @Param("inventoryId") Long inventoryId,
            @Param("quantityChange") Integer quantityChange
    );

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Inventory i
            SET i.reserved = i.reserved + :quantity,
                i.version = i.version + 1
            WHERE i.id = :inventoryId
              AND i.onHand - i.reserved >= :quantity
              AND :quantity > 0
            """)
    int reserveStock(@Param("inventoryId") Long inventoryId,
                     @Param("quantity") Integer quantity);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE Inventory i
            SET i.reserved = i.reserved - :quantity,
                i.version = i.version + 1
            WHERE i.id = :inventoryId
              AND :quantity > 0
              AND i.reserved >= :quantity
            """)
    int releaseReservation(@Param("inventoryId") Long inventoryId,
                           @Param("quantity") Integer quantity);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
    UPDATE Inventory i
    SET i.onHand = i.onHand - :quantity,
        i.reserved = i.reserved - :quantity,
        i.version = i.version + 1
    WHERE i.id = :inventoryId
      AND :quantity > 0
      AND i.reserved >= :quantity
    """)
    int dispatchStock(
            @Param("inventoryId") Long inventoryId,
            @Param("quantity") Integer quantity
    );
}
