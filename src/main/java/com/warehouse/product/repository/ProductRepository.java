package com.warehouse.product.repository;

import com.warehouse.product.entity.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductRepository extends JpaRepository<Product, Long> {
    boolean existsBySku(String sku);

    boolean existsBySkuAndIdNot(String sku, Long id);

    Page<Product> findBySkuContainingIgnoreCaseOrNameContainingIgnoreCase(
            String sku,
            String name,
            Pageable pageable
    );
}
