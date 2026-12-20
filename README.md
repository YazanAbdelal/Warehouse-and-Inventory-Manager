# Warehouse Management System

[![CI](https://github.com/YazanAbdelal/Warehouse-and-Inventory-Manager/actions/workflows/ci.yml/badge.svg)](https://github.com/YazanAbdelal/Warehouse-and-Inventory-Manager/actions/workflows/ci.yml)

A portfolio-quality warehouse and inventory management backend built with Java 21, Spring Boot 4, PostgreSQL, Flyway, Testcontainers, and Docker.

The project focuses on transactional consistency: stock reservations and order fulfillment use atomic conditional SQL updates, all order items reserve together or roll back together, and every stock change is recorded in an inventory movement audit trail.

**Documentation:** [Design decisions](docs/design-decisions.md) · [API examples](docs/api-examples.http)

## Features

- **Products**
  - Create, read, update, and delete products.
  - Paginated listing with sorting and case-insensitive search by SKU or name.
  - Unique SKU enforcement.
- **Warehouses**
  - Create, read, and patch warehouses.
  - Paginated listing with sorting and search by name or location.
- **Inventory**
  - Create stock records per product/warehouse pair.
  - Paginated inventory views by warehouse or product with scoped search.
  - Atomic stock adjustments that cannot reduce on-hand stock below reserved stock.
  - Paginated movement history with movement-type filtering.
  - Audit trail for stock received, adjusted, reserved, released, and dispatched.
- **Orders**
  - Create orders and atomically reserve all requested stock.
  - Cancel reserved orders and release reservations.
  - Fulfill reserved orders and dispatch stock.
  - Deterministic item processing order to reduce deadlock risk.
  - Idempotent order creation with the `Idempotency-Key` header.
  - Paginated order listing with sorting and status filtering.
- **API documentation**
  - OpenAPI spec at `/v3/api-docs`.
  - Swagger UI at `/swagger-ui.html`.
- **Operations**
  - Flyway database migrations.
  - Spring Boot Actuator health and info endpoints with liveness/readiness probes.
  - Graceful shutdown support.
  - Multi-stage `Dockerfile` running the application as a non-root user.
  - Docker Compose for PostgreSQL and the application.
  - GitHub Actions CI with PostgreSQL + Testcontainers integration tests and a Docker image build.

## Tech Stack

- Java 21
- Spring Boot 4.0.10
- Spring Web MVC
- Spring Data JPA / Hibernate
- PostgreSQL 17
- Flyway
- springdoc-openapi / Swagger UI
- JUnit 5, Mockito, Testcontainers
- Docker / Docker Compose
- Maven Wrapper

## Architecture

The application is a modular monolith organized by feature:

```text
src/main/java/com/warehouse/
├── common/       # shared DTOs, exceptions, OpenAPI config
├── inventory/    # stock records, adjustments, movements
├── order/        # orders, order items, reservation workflow
├── product/      # product catalog
└── warehouse/    # warehouse management
```

```mermaid
flowchart LR
    Client([HTTP client]) --> API[Spring Web MVC controllers]

    subgraph app [Warehouse management modular monolith]
        direction TB
        Product[product module]
        Warehouse[warehouse module]
        Inventory[inventory module]
        Order[order module]

        API --> Product
        API --> Warehouse
        API --> Inventory
        API --> Order
        Order --> Inventory
        Order --> Product
        Order --> Warehouse
        Inventory --> Product
        Inventory --> Warehouse
    end

    Product --> DB[(PostgreSQL)]
    Warehouse --> DB
    Inventory --> DB
    Order --> DB
```

### Consistency model

- Inventory updates use atomic conditional SQL statements to prevent overselling under concurrency.
- Order creation processes items in deterministic `(productId, warehouseId)` order.
- If any item fails to reserve, the transaction rolls back all earlier reservations and movements.
- Cancel and fulfill acquire a pessimistic row lock on the order, so concurrent terminal transitions on the same order are serialized and only one succeeds.
- `POST /orders` optionally accepts an `Idempotency-Key`. Replaying the same key with the same payload returns the existing order and reserves stock only once. Reusing the same key with a different payload returns `409 Conflict`.
- Inventory movements are written in the same transaction as the corresponding stock change.

See [Design decisions](docs/design-decisions.md) for the rationale behind these choices.

### Order lifecycle

```mermaid
stateDiagram-v2
    [*] --> RESERVED: POST /orders
    RESERVED --> CANCELLED: POST /orders/{id}/cancel
    RESERVED --> FULFILLED: POST /orders/{id}/fulfill
    CANCELLED --> [*]
    FULFILLED --> [*]
```

Only `RESERVED` orders can be canceled or fulfilled. Cancellation releases the reservation; fulfillment dispatches the reserved stock.

### Idempotent order creation flow

```mermaid
sequenceDiagram
    autonumber
    participant Client
    participant API as OrderController
    participant Service as OrderService
    participant DB as PostgreSQL

    Client->>API: POST /orders + Idempotency-Key
    API->>Service: createOrder(request, key)
    Service->>DB: pg_advisory_xact_lock(hash(key))
    Service->>DB: find order by idempotency_key
    alt Key already exists
        DB-->>Service: existing order
        Service->>Service: compare request_hash
        alt Same payload
            Service-->>API: existing order
            API-->>Client: 201 Created
        else Different payload
            Service-->>API: IdempotencyConflictException
            API-->>Client: 409 Conflict
        end
    else New key
        Service->>DB: reserve stock atomically
        Service->>DB: save movements and order
        DB-->>Service: commit
        Service-->>API: new order
        API-->>Client: 201 Created
    end
```

## Getting Started

### Prerequisites

- Java 21
- Docker with Compose support

### Run the full stack with Docker Compose

```bash
docker compose up --build -d
```

This starts PostgreSQL and the application. The app is available at `http://localhost:8080`; Flyway applies all migrations automatically.

Follow application logs with:

```bash
docker compose logs -f app
```

### Run locally for development

Start only PostgreSQL:

```bash
docker compose up -d postgres
```

Run the application with the `dev` profile:

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

The `dev` profile enables SQL logging. The application starts on `http://localhost:8080`.

Useful URLs:

- Swagger UI: `http://localhost:8080/swagger-ui.html`
- OpenAPI JSON: `http://localhost:8080/v3/api-docs`
- Health check: `http://localhost:8080/actuator/health`
- Liveness probe: `http://localhost:8080/actuator/health/liveness`
- Readiness probe: `http://localhost:8080/actuator/health/readiness`
- Application info: `http://localhost:8080/actuator/info`

### Stop and remove data

```bash
docker compose down -v
```

## API Overview

Ready-to-run requests for all endpoints, including error cases, are in [docs/api-examples.http](docs/api-examples.http).

List endpoints return a shared page envelope:

```json
{
  "content": [],
  "page": 0,
  "size": 20,
  "totalElements": 0,
  "totalPages": 0,
  "first": true,
  "last": true
}
```

Common pagination parameters: `page`, `size`, and `sort` (for example `sort=createdAt,desc`). Page size is capped at `100`; invalid pagination, enum filters, or sort properties return `400 Bad Request`.

Errors use a consistent JSON body:

```json
{
  "timestamp": "2026-12-20T14:35:28.480",
  "status": 404,
  "error": "Not Found",
  "message": "Product not found with id: 999",
  "path": "/api/products/999",
  "validationErrors": null
}
```

Validation failures include a `validationErrors` map keyed by field name.

### Products

| Method | Endpoint | Description |
|---|---|---|
| `GET` | `/api/products` | Paginated list; optional `search` by SKU/name |
| `GET` | `/api/products/{id}` | Get product |
| `POST` | `/api/products` | Create product |
| `PUT` | `/api/products/{id}` | Update product |
| `DELETE` | `/api/products/{id}` | Delete product |

### Warehouses

| Method | Endpoint | Description |
|---|---|---|
| `GET` | `/api/warehouses` | Paginated list; optional `search` by name/location |
| `GET` | `/api/warehouses/{id}` | Get warehouse |
| `POST` | `/api/warehouses` | Create warehouse |
| `PATCH` | `/api/warehouses/{id}` | Partially update warehouse |

### Inventory

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/api/warehouses/{warehouseId}/inventory` | Create stock record |
| `GET` | `/api/warehouses/{warehouseId}/inventory` | Paginated warehouse inventory; optional `search` by product SKU/name |
| `GET` | `/api/inventory/{productId}` | Paginated product inventory; optional `search` by warehouse name/location |
| `POST` | `/api/inventory/adjustments` | Adjust on-hand stock and record movement |
| `GET` | `/api/inventory/{inventoryId}/movements` | Paginated movements; optional `movementType` filter |

### Orders

| Method | Endpoint | Description |
|---|---|---|
| `POST` | `/orders` | Create order and reserve stock; optional `Idempotency-Key` header |
| `GET` | `/orders` | Paginated list; optional `status` filter |
| `GET` | `/orders/{orderId}` | Get order with item details |
| `POST` | `/orders/{orderId}/cancel` | Cancel reserved order and release stock |
| `POST` | `/orders/{orderId}/fulfill` | Fulfill reserved order and dispatch stock |

### Example: create an order

```bash
curl -X POST http://localhost:8080/orders \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: order-001' \
  -d '{
    "items": [
      {
        "productId": 1,
        "warehouseId": 1,
        "quantity": 2
      }
    ]
  }'
```

## Database Migrations

Flyway migrations live in `src/main/resources/db/migration`:

- `V1` products
- `V2` warehouses
- `V3` inventory
- `V4` inventory movements
- `V5` orders
- `V6` order items and item indexes
- `V7` order idempotency and order listing indexes
- `V8` inventory/movement listing and sorting indexes
- `V9` order request fingerprint for idempotency conflict detection

## Tests

```bash
./mvnw test
```

Test coverage includes:

- Inventory service unit tests.
- Order service unit tests.
- PostgreSQL repository and concurrency tests using Testcontainers.
- Order service integration tests, including concurrent oversell protection, concurrent idempotent order creation with payload conflict detection, and concurrent cancel/fulfill transition locking.
- Catalog/inventory listing integration tests for pagination, search, and filtering.
- HTTP-level MockMvc tests for status codes, validation errors, idempotency headers, malformed JSON, invalid enum filters, invalid sort properties, and page-size limits.

`WarehouseManagementSystemApplicationTests` expects the local PostgreSQL from `compose.yaml` to be running on port `5432`. The other integration tests start isolated PostgreSQL containers through Testcontainers.

## What I'd Improve Next

This project is intentionally scoped as a portfolio backend. If it evolved toward a production deployment, the next improvements would be:

- **Authentication and authorization** — gateway-level or service-to-service auth, since user accounts remain out of scope for the current domain.
- **Observability** — structured JSON logs, request correlation IDs, Micrometer/Prometheus metrics, and distributed tracing hooks.
- **Reservation expiry** — scheduled cleanup of stale `RESERVED` orders with matching stock and movement releases.
- **Reporting** — low-stock summaries, warehouse valuation, and operational dashboards.
- **Load testing** — concurrency and throughput tests for order creation and inventory adjustments under realistic database sizes.
- **Externalized secrets** — replace local Compose credentials with platform-managed secrets for non-local deployments.

## Scope Notes

- This is an internal warehouse/order processing API; authentication and user management are intentionally out of scope.
- The API is pre-auth and has no customer or user ownership attributes.
