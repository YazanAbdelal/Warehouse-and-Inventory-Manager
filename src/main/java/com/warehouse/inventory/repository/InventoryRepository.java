package com.warehouse.inventory.repository;

import com.warehouse.inventory.entity.Inventory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface InventoryRepository extends JpaRepository<Inventory, Long> {
    @EntityGraph(attributePaths = {"product", "warehouse"})
    Optional<Inventory> findByProductIdAndWarehouseId(
            Long productId,
            Long warehouseId
    );

    @EntityGraph(attributePaths = {"product", "warehouse"})
    List<Inventory> findAllByWarehouseId(Long warehouseId);

    @EntityGraph(attributePaths = {"product", "warehouse"})
    List<Inventory> findAllByProductId(Long productId);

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