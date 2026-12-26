# Tomato Live

Real-time food delivery backend built with Java 17 and Spring Boot 3.

## Requirements and local setup

- Java 17. A global Maven installation is not required; use the Maven Wrapper files in this project (`.\mvnw.cmd` on Windows, `./mvnw` on macOS/Linux).
- Docker Compose v2 for local PostgreSQL, Redis, and RabbitMQ services.

Copy `.env.example` to `.env` and replace every `CHANGE_ME` value with a local value before starting Compose. `.env` is ignored by Git. Keep the assessment webhook signing value in `PAYMENT_WEBHOOK_SECRET` when exercising that contract; `.env.example` intentionally contains only a placeholder. Do not use the assessment value as a production credential.

To start the full local stack:

```powershell
Copy-Item .env.example .env
# Edit .env and replace every CHANGE_ME value
docker compose up --build -d
docker compose ps
docker compose logs --tail 100 app
```

To start only dependencies, run `docker compose up -d postgres redis rabbitmq`. Compose reads `.env` for its own processes; a separately started application process needs those values in its environment. Start the app with `.\mvnw.cmd spring-boot:run` on Windows or `./mvnw spring-boot:run` on macOS/Linux. Flyway applies the migrations at application startup and Hibernate validates the schema.

Swagger UI is available at `/docs`; the OpenAPI document is at `/api-docs`.

## Initial API

- `POST /api/v1/auth/register` creates a customer account.
- `POST /api/v1/auth/login` authenticates an account and returns a signed JWT.

Registration is intentionally limited to the customer role. Restaurant, rider, and admin identities must be provisioned through a controlled administrative workflow; public registration cannot grant privileged roles.

## Phase 2 order API

- `POST /api/orders` - customer only; requires `Idempotency-Key` (1-128 characters). Body: `{"restaurantId":"<restaurant-user-uuid>","items":[{"menuItemId":"<menu-item-uuid>","quantity":2}]}`.
- `GET /api/orders/{id}` - visible to the owning customer, owning restaurant, assigned rider, or admin. Other users receive `404` to avoid disclosing order existence.
- `POST /api/orders/{id}/status` - body: `{"status":"ACCEPTED"}`. The state sequence is `PLACED -> ACCEPTED -> READY -> PICKED_UP -> DELIVERED`; invalid transitions return `409`.

Prices are loaded from available menu items in PostgreSQL and copied into order-item snapshots; clients cannot set prices. Restaurant account and menu item records must already exist. This phase does not add restaurant/menu provisioning endpoints. The same customer/key/request returns the existing order; reusing a key for a different request returns `409`. Optional `deliveryLat` and `deliveryLng` may be included together to enable rider dispatch; older order requests without them remain valid but cannot be geospatially dispatched.

Cancellation is represented by status `CANCELLED`: the customer may cancel only a `PLACED` order; its restaurant may cancel an `ACCEPTED` or `READY` order; admins may cancel any nonterminal order. Only the owning restaurant can accept/mark-ready orders, and only the assigned rider can mark pickup/delivery (assignment is part of a later phase).

## Phase 3 payment webhook

- `POST /api/payments/webhook` is public to the network and authenticated by `X-Signature`, not a JWT.
- Signature format: `t=<unix seconds>,v1=<hex HMAC-SHA256>`. The digest is HMAC-SHA256 using the UTF-8 `PAYMENT_WEBHOOK_SECRET` over the timestamp, a dot, and the exact raw request bytes. Signatures outside the default five-minute tolerance are rejected.
- A successful body has `id`, `type: "payment.succeeded"`, and `data.order_id` (order UUID) plus numeric `data.amount` (same currency units as the stored order total).
- Verified but unsupported event types are stored as ignored and acknowledged without payment changes. Successful events require an existing order and exact amount match. Duplicate identical event IDs return the prior result; reusing an event ID with a different body returns `409`.
- Flyway migration V3 creates unique webhook-event and per-order payment records. An order cannot transition to `ACCEPTED` until a successful payment record exists.
- Compose requires `PAYMENT_WEBHOOK_SECRET` from the environment. `.env.example` contains a placeholder rather than a signing secret. For assessment runs, supply the required assessment value through ignored `.env` or the deployment environment; use a separately managed secret for production.

## Phase 4 rider location and availability

- `POST /api/riders/{id}/location` accepts `{"lat":13.0827,"lng":80.2707}`. Riders may update only their own location; admins may update any existing rider profile. Both coordinates are range-validated, and the response includes the rider ID, coordinates, last update timestamp, and computed online flag.
- Redis stores coordinates in the `tomato:riders:geo` GEO set, with rider UUID as the member and longitude/latitude as the GEO point. `GEOADD` on that stable member updates an existing rider's point. The persistent `rider_profiles.last_location_update` field records heartbeat time in PostgreSQL; coordinates are intentionally cache data, not duplicated as a relational location table.
- Online is derived from a heartbeat strictly newer than 60 seconds. `RiderAvailabilityService.findNearbyAvailableRiders(...)` uses Redis GEO radius search in ascending distance order, then filters only those candidate IDs in PostgreSQL for a fresh heartbeat, `accepting_orders`, and current assigned-order count below the rider's configured `capacity`. It does not scan all riders in PostgreSQL. Orders in `ACCEPTED`, `READY`, and `PICKED_UP` count against capacity. Results are an availability snapshot, not a reservation; dispatch assignment must atomically recheck/reserve capacity to prevent concurrent overbooking.
- Dispatch uses this service to select nearby candidates, then rechecks capacity under a PostgreSQL row lock before creating an offer.
- Flyway migration V4 adds `rider_profiles`; an existing Rider entity/table was not present. Rider-profile/capacity provisioning is not exposed as an HTTP endpoint in this phase, so profiles and their configured capacity must be provisioned by the future rider onboarding/admin workflow.
- Rider API integration tests use H2 plus a mocked Redis template; unit tests mock `GeoOperations`. No live Redis service was available, so Redis command execution has not been verified against a running Redis server.

## Phase 5 asynchronous dispatch and offers

- When a restaurant transitions a paid order to `READY`, that same PostgreSQL transaction creates a dispatch job and durable outbox event. A scheduled outbox relay publishes `OrderReadyEvent` to RabbitMQ and marks it published only after a positive publisher confirm. A crash after broker confirmation but before the database update can redeliver; the consumer is idempotent by locking the unique per-order dispatch job and checking its state/active offer.
- The asynchronous listener invokes `RiderAvailabilityService` using the order's persisted delivery coordinates and configurable `DISPATCH_SEARCH_RADIUS_METERS` (default 5,000). It walks candidates in nearest-first order and creates a persistent offer for the first rider whose availability and capacity still pass a PostgreSQL row-lock recheck.
- `GET /api/riders/{id}/offers` returns pending offers as `{"offers":[{"offer_id":"...","order_id":"..."}]}`. Riders can view only their own; admins may view a rider's offers. `POST /api/riders/{id}/offers/{offerId}/accept` is restricted to the intended authenticated rider.
- Offers expire exactly 30 seconds after creation. A scheduled database poll expires due offers and resumes searching; it does not depend on process-local timers. Expiry changes the offer status and clears its reservation in PostgreSQL, then dispatch tries the next unoffered nearby rider. Exhausted/no-coordinate jobs remain persisted for audit.
- A pending offer is the capacity reservation. Creation locks the rider profile and checks assigned active orders plus unexpired pending offers before writing it. Acceptance locks the order, dispatch job, offer, and rider profile in consistent order; it atomically converts that reservation into the order's assigned rider and marks the dispatch job assigned. Unique order/rider and order/attempt constraints prevent duplicate offers, and the dispatch job's unique active-offer field allows at most one current offer per order. The order workflow status remains `READY` on rider acceptance to preserve the Phase 2 state machine; assignment and dispatch status are updated in the same transaction.
- RabbitMQ delivery uses durable queue/exchange declarations, retry/dead-letter configuration, publisher confirms, and database idempotency. In the absence of delivery coordinates, dispatch marks the job exhausted instead of inventing a search location.

## Phase 6 live tracking and ETA

- `GET /api/orders/{id}/track` opens an authenticated SSE (`text/event-stream`) connection. The owning customer, assigned rider, and admin may subscribe; other users receive a consistent `403`. The first `tracking` event includes current order status, assigned rider ID, latest available rider location, ETA when computable, and a terminal flag.
- Order status and rider assignment updates are published through Spring transaction events after the database transaction commits. Rider location updates are published after the heartbeat/GEO update transaction commits. Subscribers are held in a thread-safe per-order in-process registry; updates are sent as `status`, `rider_assigned`, or `rider_location` events without periodic database polling. Delivery and cancellation send a terminal update and complete the stream.
- Rider coordinates are read from the latest coordinate value cached alongside Redis GEO; the profile's PostgreSQL `last_location_update` supplies the timestamp. No location is synthesized. If rider coordinates or order delivery coordinates are missing, location/ETA are absent from the payload.
- ETA uses Haversine straight-line distance divided by `TRACKING_AVERAGE_SPEED_METERS_PER_SECOND` (default `5.0`). It is an approximate distance-based estimate, not a route calculation or live-traffic prediction.
- Live SSE connection behavior is tested with mocked emitters/registries and Spring MVC tests; no multi-instance pub/sub is configured. The in-memory emitter registry is process-local, so clients connected to one instance will not receive updates published only on another instance. A shared broker (for example Redis Pub/Sub) and live web-server/load-balancer testing remain operational follow-ups.

## Phase 7 AI-powered customer support

- `POST /api/support/ask` accepts `{"orderId":"<uuid>","question":"Where is my order?"}`. Authenticated customers may ask only about their own orders; admins may request operational information. Other roles are denied. Responses include the grounded answer mode, order snapshot, payment/status event timestamps, rider location/ETA when available, and structured delay classification.
- `SupportDataService` reads the order, append-only `order_status_events`, payment record, assigned rider profile/latest Redis coordinate, and the existing ETA service. Missing values remain absent rather than being fabricated. For privacy, responses expose restaurant/rider IDs but not account emails; the current schema has no restaurant display-name profile.
- No external LLM provider or API key is configured. Responses therefore use deterministic, data-grounded rules and report `mode: "RULE_BASED"`. `SupportAnswerGenerator` is an optional provider extension point; if a provider is added and fails, answers fall back to rules and provider exception details are not exposed. No real AI provider was called or tested.
- Delay reasons are emitted only when persisted status/payment evidence is past a configured threshold: payment 15 minutes, preparation 30 minutes, rider assignment 10 minutes, pickup 10 minutes, and delivery 45 minutes. Override through `SUPPORT_*_DELAY_THRESHOLD` ISO-8601 duration environment variables. Responses contain the evidence, observed timestamp, elapsed time, and threshold; insufficient evidence yields no classification.
- Flyway V6 adds order status event history used for event timelines and delay evidence.

## Tests

Run `.\mvnw.cmd clean verify` on Windows or `./mvnw clean verify` on macOS/Linux. Order, rider, dispatch, support, and tracking database integration tests use the H2 test profile with Flyway migrations; they do not verify PostgreSQL-specific row-lock behavior against a running PostgreSQL server. Redis GEO, RabbitMQ, and SSE emitters are mocked in unit/integration tests; these tests do not establish live-service behavior.

## Phase 8 assessment evaluation hooks

- `POST /api/eval/actors` is disabled by default (`EVALUATION_ENABLED=false`). When disabled, the security filter denies the route and the controller bean is not registered. Enable it only in an isolated assessment environment by setting `EVALUATION_ENABLED=true` for the app process/container; turn it back off for normal deployments.
- The request contract is `{"riders":10,"restaurants":3,"customers":5,"near":{"lat":13.0827,"lng":80.2707},"rider_capacity":2}`. Bounds are validated (riders 0-200, restaurants 0-50, customers 0-100, capacity 1-100).
- The response is exactly three arrays: `riders` items contain `id`, `token`, `capacity`; `restaurants` and `customers` items contain `id`, `token`. Actors are persisted in PostgreSQL, JWTs are issued by the existing JWT service, and each rider gets a persistent profile and Redis GEO location at the requested `near` coordinates. Passwords are random, BCrypt-hashed, and never returned.
- Evaluation integration tests verify disabled-route denial and enabled actor persistence/response structure; the location writer is mocked in that focused test. The workflow integration test drives registration, idempotent order creation, HMAC payment, outbox publication with a mocked RabbitMQ confirm, dispatch, rider offer/acceptance, tracking endpoint startup, delivery, and database-grounded support. No live PostgreSQL, Redis, or RabbitMQ service is available in this environment.
- The optional 200-order/100-rider performance simulator was not added or run: without live PostgreSQL, Redis GEO, and RabbitMQ it would measure mocked/test-database behavior rather than deployment dispatch performance. No dispatch latency or throughput figures are claimed. Existing H2 concurrency tests remain correctness tests, not load benchmarks.

Assessment webhook signing uses the raw body and `X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256>`. Keep `PAYMENT_WEBHOOK_SECRET` in the deployment environment/secret store; the documented assessment value is a test fixture, not a production credential.

## Phase 9 deployment readiness

### Project and architecture

Tomato Live is a Java 17 / Spring Boot 3.4 REST backend for customer identity, order and payment flows, rider availability and dispatch, live tracking, and grounded order support. The code is divided by domain under `com.tomato.live` (identity, order, payment, restaurant, rider, dispatch, tracking, support, and evaluation); `config` and `common` hold cross-cutting setup. See [ARCHITECTURE.md](ARCHITECTURE.md) for state and messaging details.

Technology: PostgreSQL 16, Flyway, Spring Data JPA, Redis 7 GEO, RabbitMQ 3.13, Spring Security with JWT and BCrypt, Spring MVC SSE, springdoc-openapi, and H2 for automated integration tests.

### Prerequisites and local setup

Install Java 17 and Docker Compose v2. Use the Maven Wrapper included in the project; a global Maven install is not required. Copy `.env.example` to `.env` and replace every `CHANGE_ME` value. Generate a JWT key with `openssl rand -base64 32`; provide the assessment webhook signing value through `PAYMENT_WEBHOOK_SECRET` when required. `.env` is ignored by Git.

To start the full local stack (services and app):

```powershell
Copy-Item .env.example .env
# Edit .env and replace all CHANGE_ME values first
docker compose up --build -d
docker compose ps
docker compose logs --tail 100 app
```

The app is at `http://localhost:8080`; PostgreSQL, Redis, and RabbitMQ ports are bound to loopback for local tools. RabbitMQ management is at `http://localhost:15672` using the credentials in `.env`. To run the app from Maven instead, start only the dependencies with `docker compose up -d postgres redis rabbitmq`, then load `.env` values into the process environment and run `.\mvnw.cmd spring-boot:run` on Windows or `./mvnw spring-boot:run` on macOS/Linux. Compose does not automatically load `.env` into a separately launched app process. On startup, Flyway applies `classpath:db/migration`; Hibernate validates the mapped schema and does not create or alter tables.

### Configuration reference

Production uses the `prod` profile. Supply each value through the deployment environment or secret manager; there are no production credentials in the example configuration. The deployment configuration requires `PAYMENT_WEBHOOK_SECRET` as an environment variable.

| Variable | Purpose |
| --- | --- |
| `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` | PostgreSQL JDBC URL and credentials |
| `DATABASE_POOL_SIZE`, `DATABASE_POOL_MIN_IDLE`, `DATABASE_CONNECTION_TIMEOUT_MS` | Hikari pool tuning |
| `REDIS_HOST`, `REDIS_PORT`, `REDIS_USERNAME`, `REDIS_PASSWORD`, `REDIS_SSL` | Redis connection; enable TLS for managed production Redis |
| `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_VHOST`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD`, `RABBITMQ_SSL` | RabbitMQ connection; use the TLS listener/port when enabled |
| `JWT_SECRET`, `JWT_EXPIRATION` | Base64-encoded random JWT key (at least 32 decoded bytes) and token duration |
| `PAYMENT_WEBHOOK_SECRET`, `PAYMENT_WEBHOOK_TOLERANCE` | HMAC signing secret and accepted timestamp window |
| `EVALUATION_ENABLED` | Defaults false; set true only for an isolated evaluation deployment |
| `CORS_ALLOWED_ORIGINS` | Comma-separated exact browser origins; empty means no cross-origin browser access |
| `RATE_LIMIT_ENABLED`, `RATE_LIMIT_WINDOW`, `RATE_LIMIT_PUBLIC_REQUESTS` | Redis-backed public endpoint rate limit settings |
| `DISPATCH_SEARCH_RADIUS_METERS`, `DISPATCH_SCHEDULER_ENABLED`, `DISPATCH_POLL_INTERVAL_MS` | Dispatch behavior |
| `TRACKING_AVERAGE_SPEED_METERS_PER_SECOND` | Straight-line ETA speed assumption |
| `SUPPORT_PAYMENT_DELAY_THRESHOLD`, `SUPPORT_PREPARATION_DELAY_THRESHOLD`, `SUPPORT_ASSIGNMENT_DELAY_THRESHOLD`, `SUPPORT_PICKUP_DELAY_THRESHOLD`, `SUPPORT_DELIVERY_DELAY_THRESHOLD` | ISO-8601 delay evidence thresholds |

Spring Boot binds standard `SERVER_*` and `SPRING_*` settings as usual. Production profile enables graceful shutdown, TLS switches, health indicators, and startup migrations. Do not set `EVALUATION_ENABLED=true` on a public production deployment: that endpoint provisions actors and returns bearer tokens. Treat the assessment webhook signing value as a secret and supply it only through the deployment environment or a secret manager.

### API and tests

Swagger UI: `/docs`; OpenAPI JSON: `/api-docs`; liveness/readiness health: `/actuator/health`. Run the H2-backed suite with `.\mvnw.cmd clean verify` on Windows or `./mvnw clean verify` on macOS/Linux. These tests exercise migrations against H2 and mock Redis/RabbitMQ operations; passing them is not a live-service verification.

A non-production test account can be created with `POST /api/v1/auth/register` using an email and a password of at least 12 characters, then authenticated with `POST /api/v1/auth/login`. Registration creates only customer accounts. Evaluation actors are separate: in an isolated stack set `EVALUATION_ENABLED=true`, restart the app, then call `POST /api/eval/actors` with `{"riders":1,"restaurants":1,"customers":1,"near":{"lat":13.0827,"lng":80.2707},"rider_capacity":1}`. The response includes short-lived-use JWTs; treat and delete them as credentials. Disable the endpoint after evaluation.

### Live service verification procedure

Run this only against the Compose stack or a deliberately provisioned staging deployment. The commands below inspect actual containers and the application. They must not be replaced by H2 test output when reporting live results.

1. Start with `docker compose up --build -d` and wait until `docker compose ps` reports each service healthy. Check `GET /actuator/health` returns `UP`. A healthy app response includes its configured DB, Redis, and Rabbit health indicators.
2. Confirm Flyway on PostgreSQL: `docker compose exec postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -c "select version, success from flyway_schema_history order by installed_rank"'`. Expect successful migrations V1 through V6.
3. Register a unique customer via `/api/v1/auth/register`, log in via `/api/v1/auth/login`, and use the returned bearer token for subsequent calls. Confirm the row exists in `app_users` and its `password_hash` is not the submitted password.
4. For order/payment/dispatch checks, enable evaluation only on this isolated stack and provision one restaurant, customer, and rider with capacity 1. Use the returned IDs/tokens. Insert one available `menu_items` row for the evaluation restaurant using `docker compose exec postgres psql` and a generated UUID, then create an order with `Idempotency-Key`, restaurant/menu IDs, quantity 1, and delivery coordinates. Repeat the identical request and verify the same order ID; change its body under the same key and expect `409`. Retrieve it with `GET /api/orders/{id}`.
5. Sign the exact webhook request bytes per the Phase 3 format (`HMAC-SHA256(PAYMENT_WEBHOOK_SECRET, unixTimestamp + "." + rawBody)`) and POST with `X-Signature: t=<timestamp>,v1=<hex>`. Expect success for a valid signature, rejection for a modified body/invalid signature, and idempotent acknowledgement when replaying the exact event. Then use the restaurant JWT to move the paid order `PLACED -> ACCEPTED -> READY`.
6. Verify outbox and RabbitMQ consumption using PostgreSQL rows: `dispatch_outbox_events.published_at` becomes non-null after a positive RabbitMQ publisher confirm, then `dispatch_jobs`/`rider_offers` appear after consumption. RabbitMQ management should show the durable `tomato.dispatch.requested` queue and message rates. To verify the rider GEO command, update location with the rider token, then run `docker compose exec redis sh -c 'redis-cli --no-auth-warning -a "$REDIS_PASSWORD" GEOPOS tomato:riders:geo <rider-uuid>'`; expect coordinates. `GET /api/riders/{id}/offers` should show the pending offer.
7. Accept the offer with that rider token. Check the order is still `READY` but now assigned, and assigned active-order count is 1. With capacity 1, a second READY order should not receive another live reservation for that rider. Wait 30 seconds in a separate unaccepted-order run and verify its pending offer expires and dispatch tries the next available rider (provision two riders for this check).
8. Open `GET /api/orders/{id}/track` with the customer bearer token using an SSE client (for example `curl -N -H "Authorization: Bearer <token>" http://localhost:8080/api/orders/<id>/track`). Check the initial `tracking` event. Update the assigned rider location and observe a `rider_location` event; finish the order and observe the terminal event/stream close.

Record each check as `PASS`, `FAIL`, or `NOT RUN`, plus date and target host. The current environment has not established that these live checks pass; no external deployment URL was supplied or tested. PostgreSQL migration history and order transitions are database evidence; Redis GEO output and RabbitMQ queue/consumer evidence are separate checks. A green Compose health check alone does not prove the whole business flow.

### Deployment steps and limitations

Build the image with `docker build -t tomato-live:<release> .`, publish it to the chosen registry, provision managed PostgreSQL/Redis/RabbitMQ, and set the production environment variables from a secret manager. Use TLS endpoints for managed Redis and RabbitMQ, restrict network ingress and database access, configure backups/restore drills and monitoring, deploy with `SPRING_PROFILES_ACTIVE=prod`, and verify health plus the live procedure above. Public app hosting, TLS termination, DNS, secret injection, and external connectivity are platform-specific manual steps; none has been completed or tested here.

Known limitations: SSE subscriptions are in-process and need shared event fan-out for multiple app replicas; ETA is straight-line and not traffic-aware; no restaurant/menu or rider onboarding API exists; support answers are rules-based and no external AI provider is configured; the public evaluation route is unsafe for ordinary production. Public endpoint rate limits use Redis and depend on a shared, protected Redis service. AI usage disclosure: AI assistance was used to inspect and prepare this project and its deployment documentation; no AI provider is called by the running support feature.
