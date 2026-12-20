package com.warehouse.order.repository;

import com.warehouse.order.entity.Order;
import com.warehouse.order.entity.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {

    @EntityGraph(attributePaths = {"items", "items.product", "items.warehouse"})
    @Query("SELECT o FROM Order o WHERE o.id = :id")
    Optional<Order> findWithItemsById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM Order o WHERE o.id = :id")
    Optional<Order> findByIdForUpdate(@Param("id") Long id);

    @EntityGraph(attributePaths = {"items", "items.product", "items.warehouse"})
    Optional<Order> findWithItemsByIdempotencyKey(String idempotencyKey);

    Page<Order> findAllByStatus(OrderStatus status, Pageable pageable);

    @Query(
            value = "SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(:key, 0))",
            nativeQuery = true
    )
    Integer acquireIdempotencyLock(@Param("key") String key);
}
