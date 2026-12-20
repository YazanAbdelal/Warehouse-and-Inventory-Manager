package com.warehouse.common.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI warehouseOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Warehouse Management System API")
                        .version("v1")
                        .description("""
                                REST API for managing products, warehouses, \
                                inventory levels, stock movements, and orders.
                                Order creation supports the optional \
                                Idempotency-Key header to prevent duplicate \
                                orders on retries.
                                """));
    }
}
