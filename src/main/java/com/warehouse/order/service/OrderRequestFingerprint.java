package com.warehouse.order.service;

import com.warehouse.order.dto.CreateOrderItemRequest;
import com.warehouse.order.dto.CreateOrderRequest;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.stream.Collectors;

final class OrderRequestFingerprint {

    private static final String VERSION = "v1";

    private OrderRequestFingerprint() {
    }

    static String compute(CreateOrderRequest request) {
        String canonical = request.items().stream()
                .sorted(
                        Comparator.comparing(CreateOrderItemRequest::productId)
                                .thenComparing(CreateOrderItemRequest::warehouseId)
                                .thenComparing(CreateOrderItemRequest::quantity)
                )
                .map(item -> item.productId()
                        + ":"
                        + item.warehouseId()
                        + ":"
                        + item.quantity())
                .collect(Collectors.joining(";"));

        return sha256(VERSION + "|" + canonical);
    }

    private static String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(
                    input.getBytes(StandardCharsets.UTF_8)
            );
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                    "SHA-256 algorithm is not available",
                    exception
            );
        }
    }
}
