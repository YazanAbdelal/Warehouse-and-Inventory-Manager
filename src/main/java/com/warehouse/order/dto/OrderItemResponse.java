package com.warehouse.order.dto;

import java.math.BigDecimal;

public record OrderItemResponse(
        Long id,
        Long productId,
        String productName,
        Long warehouseId,
        String warehouseName,
        Integer quantity,
        BigDecimal unitPrice,
        BigDecimal subtotal
) {
}