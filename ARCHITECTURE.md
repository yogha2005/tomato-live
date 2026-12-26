# Architecture

## Runtime boundaries

The Spring Boot application is organized by domain: identity issues customer JWTs and encodes passwords with BCrypt; order owns the order state machine and idempotency; payment verifies signed webhooks; rider owns availability and location; dispatch owns durable jobs, offers, and the outbox; tracking exposes authenticated SSE; support builds evidence-grounded answers. PostgreSQL is the source of truth. Redis provides rider GEO lookup and latest-coordinate cache. RabbitMQ carries dispatch work. Flyway owns schema changes and Hibernate runs in validate mode.

## Order lifecycle

Orders begin `PLACED`, move through `ACCEPTED`, `READY`, `PICKED_UP`, and `DELIVERED`, or become `CANCELLED` under role and state rules. Acceptance requires a successful payment. Only the restaurant owning the order advances it to accepted/ready; the assigned rider performs pickup/delivery. Rider assignment is stored separately from the order state, so accepting an offer leaves the order `READY`.

## Idempotency and payments

`order_idempotency_keys` is unique by `(customer_id, idempotency_key)` and stores a normalized request hash and order reference. Repeating the same request returns the original order; changing a request with the same key is a conflict. Payment webhook event IDs are persisted uniquely with their body hash/result. HMAC verification covers the timestamp and exact raw body, with a bounded timestamp tolerance; valid duplicate events are acknowledged consistently and conflicting reuse is rejected.

## RabbitMQ outbox

The transaction that makes an eligible paid order `READY` also inserts a dispatch job and `ORDER_READY` outbox event. A scheduled relay publishes a durable message with correlated publisher confirms and mandatory routing. It marks the event published only after a positive confirm and no return. If it crashes after broker confirmation but before the DB update, it can publish again. The consumer is idempotent against the unique dispatch job and its locked state. Broker queue/exchange declarations are durable and failures route to a dead-letter queue.

## Rider selection and capacity

Dispatch asks Redis GEO for nearby candidates, sorted by distance. PostgreSQL then filters candidate IDs for accepting status, recent heartbeat, and current active work. Redis is a candidate index, not the capacity authority. A rider row lock protects reservation creation and acceptance; capacity counts assigned active orders plus unexpired pending offers. Unique order/rider and attempt constraints prevent duplicate offers. This protects capacity across concurrent dispatch transactions within PostgreSQL.

## Offer expiration

Each pending offer expires 30 seconds after creation. A scheduled poll locks the related order/job/offer, marks due offers expired, clears the active reservation, and resumes candidate search. Expiration is persisted, so it does not rely on a local timer surviving process restarts.

## Redis GEO and tracking

Rider location updates write the stable rider UUID member into the `tomato:riders:geo` set with longitude/latitude, cache latest coordinates, and persist heartbeat time in PostgreSQL. Online freshness comes from the heartbeat. Authenticated SSE subscribers receive an initial `tracking` snapshot and status, assignment, or rider-location events; terminal delivery/cancellation completes the stream. The registry is process-local, so cross-replica event delivery is not implemented. ETA is a Haversine straight-line estimate using a configured average speed.

## AI support

Support composes order status, payment/status timestamps, rider coordinates, and ETA into a bounded evidence snapshot and reports threshold-based delay classification. The current responder is deterministic and rule-based. `SupportAnswerGenerator` is an extension seam; no provider credentials, remote model calls, or provider behavior are part of this deployment.
