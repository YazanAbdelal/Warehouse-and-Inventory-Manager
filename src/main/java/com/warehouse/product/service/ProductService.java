package com.warehouse.product.service;

import com.warehouse.common.exception.DuplicateResourceException;
import com.warehouse.product.dto.ProductRequest;
import com.warehouse.product.entity.Product;
import com.warehouse.product.repository.ProductRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class ProductService {

    private final ProductRepository productRepository;

    public ProductService(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    @Transactional(readOnly = true)
    public Page<Product> getProducts(String search, Pageable pageable) {
        if (search == null || search.isBlank()) {
            return productRepository.findAll(pageable);
        }

        String query = search.trim();

        return productRepository
                .findBySkuContainingIgnoreCaseOrNameContainingIgnoreCase(
                        query,
                        query,
                        pageable
                );
    }

    public Optional<Product> getProductById(Long id) {
        return productRepository.findById(id);
    }

    public Product createProduct(ProductRequest request) {

        if (productRepository.existsBySku(request.sku())) {
            throw new DuplicateResourceException(
                    "Product with SKU " + request.sku() + " already exists"
            );
        }

        Product product = new Product(
                request.sku(),
                request.name(),
                request.description(),
                request.price()
        );

        return productRepository.save(product);
    }

    public Optional<Product> updateProduct(Long id, ProductRequest request) {

        Optional<Product> optionalProduct = productRepository.findById(id);

        if (optionalProduct.isEmpty()) {
            return Optional.empty();
        }

        if (productRepository.existsBySkuAndIdNot(request.sku(), id)) {
            throw new IllegalArgumentException(
                    "Another product with SKU " + request.sku() + " already exists"
            );
        }

        Product product = optionalProduct.get();

        product.setSku(request.sku());
        product.setName(request.name());
        product.setDescription(request.description());
        product.setPrice(request.price());

        return Optional.of(productRepository.save(product));
    }

    public boolean deleteProduct(Long id) {

        if (!productRepository.existsById(id)) {
            return false;
        }

        productRepository.deleteById(id);
        return true;
    }
}
