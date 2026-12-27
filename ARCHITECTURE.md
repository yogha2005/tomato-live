# Architecture

## Runtime

One Spring Boot deployable contains identity, orders, payments, rider location, dispatch, tracking and support modules. PostgreSQL is authoritative. Redis stores rider GEO points and latest coordinates. RabbitMQ carries dispatch messages. Flyway owns the schema.

~~~mermaid
flowchart LR
  C[Customer and restaurant clients] --> API[Spring Boot API]
  R[Rider app] --> API
  API --> PG[(PostgreSQL)]
  API --> Redis[(Redis GEO)]
  PG --> Relay[Outbox relay]
  Relay --> MQ[(RabbitMQ)]
  MQ --> Worker[Dispatch consumer]
  Worker --> Redis
  Worker --> PG
  API --> SSE[Authenticated SSE]
  SSE --> C
~~~

## Data model

| Records | Purpose |
| --- | --- |
| app_users, rider_profiles | Roles, password hashes, rider capacity and heartbeat |
| restaurant_locations, menu_items | Pickup coordinates and menu prices |
| customer_orders, order_items | Order state, assigned rider and price snapshots |
| order_idempotency_keys | Customer-scoped request keys and request hashes |
| payments, payment_webhook_events | Payment state and replay detection |
| dispatch_jobs, dispatch_outbox_events, rider_offers | Durable work, active reservation and offer history |
| order_status_events | Status history and support evidence |

## Order and payment

Orders progress from PLACED to ACCEPTED, READY, PICKED_UP and DELIVERED. Cancellation follows role and state rules. Payment must succeed before acceptance. The webhook verifies the timestamp and exact raw body with HMAC-SHA256. Event IDs and body hashes prevent conflicting replays.

Order creation locks the customer row, checks the unique customer/key record and stores the order and idempotency record in one transaction. Prices are taken from the restaurant menu.

## Dispatch

The READY transition commits a dispatch job and outbox event with the order. A scheduled relay publishes to RabbitMQ and waits for a publisher confirm. Duplicate delivery is safe because the job is checked under a database lock.

Redis GEO returns nearby riders in distance order. PostgreSQL filters stale heartbeats and capacity. Dispatch locks the order, job and rider profile before creating a pending offer. Capacity includes active assignments and unexpired reservations. Acceptance locks the same authoritative records and atomically converts the reservation to an assignment. A second acceptance cannot assign the same order.

Offers expire after 30 seconds. Acceptance checks the deadline while holding locks and rejects late requests. A scheduled poll expires offers and tries the next rider. Jobs with no currently available rider are retried after five seconds. Riders are considered offline after 60 seconds without a heartbeat.

## Tracking

An authenticated SSE stream sends an initial snapshot and subsequent status, assignment and rider-location updates. ETA uses Haversine distance and a configured average speed. The subscription registry is process-local. Run one app replica until shared event fan-out is implemented.

## Support

Support retrieves an authorized order, payment and status history, and available rider coordinates. Delay classifications use persisted evidence and configurable thresholds. The optional model chooses a read-only function through the Responses API. The application renders the answer using the authorized snapshot. When the provider is disabled or fails, deterministic responses remain available.

## Operational limits

Dispatch searches around the restaurant pickup coordinates. For legacy restaurants without a stored location, it falls back to the order's delivery coordinates. ETA is a straight-line estimate. The H2 suite mocks external services, so live PostgreSQL, Redis, RabbitMQ and load testing remain necessary for deployment verification.
