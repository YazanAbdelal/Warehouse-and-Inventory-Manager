# Design Decisions

This document records the main engineering decisions behind the warehouse management system and the trade-offs behind them.

## 1. Modular monolith organized by feature

The application is a single deployable Spring Boot service split into feature packages:

- `product` — product catalog.
- `warehouse` — warehouse locations.
- `inventory` — stock levels, adjustments, and movement history.
- `order` — order reservation, cancellation, and fulfillment.
- `common` — shared pagination DTOs, error handling, and OpenAPI configuration.

A modular monolith keeps transactions and local consistency straightforward while still giving each business area clear boundaries. Splitting these modules into services at this stage would add distributed transactions, messaging, and operational overhead without solving a current problem.

## 2. Atomic stock reservations instead of read-modify-write

Inventory updates are implemented as conditional SQL statements. For example, reservation only increments `reserved` when enough available stock exists:

```sql
UPDATE inventory
SET reserved = reserved + :quantity,
    version = version + 1
WHERE id = :id
  AND (on_hand - reserved) >= :quantity
  AND :quantity > 0
```

The service checks the number of updated rows. A zero-row update means the reservation failed, and the order transaction rolls back. This prevents overselling when multiple orders compete for the same stock, without relying on application-level locks or stale reads.

Inventory also has an `@Version` column for optimistic concurrency, and database constraints enforce:

- `on_hand >= 0`
- `reserved >= 0`
- `reserved <= on_hand`

## 3. Deterministic order processing and all-or-nothing reservations

Order creation runs inside one transaction:

1. Validate the request and reject duplicate product/warehouse pairs.
2. Sort items by `(productId, warehouseId)`.
3. Reserve stock and write a `STOCK_RESERVED` movement for each item.
4. Persist the order and its items.
5. Commit, or roll back all earlier reservations and movements if any item fails.

Deterministic ordering reduces the risk of lock-order deadlocks when concurrent orders touch the same inventory rows.

## 4. Pessimistic locking for order state transitions

Cancellation and fulfillment must not race with each other. Both operations load the order using `findByIdForUpdate`, which applies a `PESSIMISTIC_WRITE` row lock:

```java
@Lock(LockModeType.PESSIMISTIC_WRITE)
@Query("SELECT o FROM Order o WHERE o.id = :id")
Optional<Order> findByIdForUpdate(@Param("id") Long id);
```

The domain entity only allows transitions from `RESERVED` to `CANCELLED` or `FULFILLED`. Concurrent requests for the same order are serialized: one transition succeeds, and the losing request sees the terminal state and fails cleanly without changing stock or writing extra movements.

## 5. Idempotent order creation with advisory locks and request fingerprints

`POST /orders` accepts an optional `Idempotency-Key` header. The implementation handles concurrent retries and payload conflicts:

1. Trim and validate the key (maximum 255 characters).
2. Acquire a PostgreSQL transaction-scoped advisory lock based on the key hash:
   `pg_advisory_xact_lock(hashtextextended(:key, 0))`.
3. Look up an existing order by `idempotency_key`.
4. If found, compare the stored request fingerprint with the incoming payload.
5. If no order exists, reserve stock and persist the order with its fingerprint.

The fingerprint is a SHA-256 hash of the canonicalized item list, so item order does not create a false conflict. The database enforces uniqueness on `idempotency_key` and a 64-character length check on `request_hash`.

Behavior:

| Request | Result |
|---|---|
| New key | Create order and reserve stock |
| Same key, same payload | Return the existing order; do not reserve stock again |
| Same key, different payload | `409 Conflict` |
| Concurrent retries with the same key | Serialized by the advisory lock; stock is reserved once |

The advisory lock is released automatically when the transaction commits or rolls back.

## 6. Consistent API errors and bounded pagination

`GlobalExceptionHandler` maps domain and web-layer exceptions to a shared `ErrorResponse` shape:

- `404 Not Found` for missing resources.
- `400 Bad Request` for validation errors, malformed JSON, invalid enum filters, invalid sort properties, and bad request parameters.
- `409 Conflict` for duplicate resources, invalid order state transitions, and idempotency payload conflicts.

List endpoints use a shared `PageResponse` envelope. Page size is capped at 100 to protect the database and response size from unbounded requests.

## 7. Flyway and database-enforced invariants

All schema changes are versioned Flyway migrations (`V1` through `V9`). Important invariants are enforced in PostgreSQL as well as in application code:

- Foreign keys between products, warehouses, inventory, movements, orders, and order items.
- Unique product SKUs and unique product/warehouse inventory records.
- Unique order idempotency keys.
- Check constraints for non-negative values, valid statuses/movement types, positive order quantities, and request hash length.
- Indexes supporting order status/date filtering, product name lookup, inventory querying, and movement history pagination.

Keeping constraints in the database protects data integrity even if a future code path bypasses a service method.

## 8. Testing strategy

- **Unit tests** cover service-level branching and failure behavior with Mockito.
- **Testcontainers integration tests** run against real PostgreSQL instances, including repository behavior and concurrency tests using latches and multiple threads.
- **Concurrency coverage** verifies oversell protection, simultaneous idempotent order creation, conflicting idempotency payloads, and concurrent cancel/fulfill transitions.
- **MockMvc tests** verify HTTP status codes, validation bodies, error envelopes, pagination limits, idempotency headers, and malformed input.

The application context test uses the local Compose PostgreSQL on port `5432`; the other integration tests start isolated PostgreSQL containers.

## 9. Operations and packaging

- A multi-stage `Dockerfile` builds with Maven and runs on a Java 21 JRE as a non-root user.
- The runtime image includes a health check against `/actuator/health`.
- Docker Compose runs PostgreSQL with a health check and starts the application only after the database is ready.
- SQL logging is enabled only in the `dev` profile.
- Graceful shutdown is enabled with a 20-second shutdown phase timeout.
- Actuator exposes health, liveness/readiness probes, and application info.
- GitHub Actions runs the full Maven verification suite with PostgreSQL and builds the Docker image.

## 10. Deliberate trade-offs and non-goals

- **Authentication and users are out of scope.** This is an internal warehouse/order processing API, and adding user ownership would distract from the inventory consistency focus.
- **Reservations do not expire automatically.** Expiration and background cleanup would require a scheduler, additional state, and release semantics.
- **No event bus or outbox.** The system is a single transactional service; an outbox pattern would only be justified if downstream consumers were introduced.
- **No caching layer.** Inventory correctness depends on transactional database reads and writes; caching would add invalidation complexity without a current performance need.
- **Local Compose credentials are development defaults.** A production deployment would inject secrets through a secret manager or platform configuration.
