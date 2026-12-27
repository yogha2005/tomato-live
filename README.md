# Tomato Live

Spring Boot 3 and Java 17 backend for paid food orders, asynchronous rider dispatch, live tracking and grounded customer support.

## Start locally

Install Java 17 and Docker Compose v2. From this directory:

```powershell
Copy-Item .env.example .env
# Replace all CHANGE_ME values in .env with local credentials.
docker compose up --build -d
docker compose ps
```

Use a random base64 JWT key containing at least 32 bytes. The app is at http://localhost:8080, Swagger UI at /docs, OpenAPI at /api-docs and health at /actuator/health. Compose runs PostgreSQL, Redis and RabbitMQ with persistent volumes. Flyway applies migrations on startup.

For an isolated assessment deployment, set `EVALUATION_ENABLED=true` and `PAYMENT_WEBHOOK_SECRET=whsec_aiopen_r2_test` in the deployment environment. The evaluation endpoint issues privileged actor tokens without authentication. Keep it disabled for normal production traffic and restrict access to the assessment environment where possible. Use separate random credentials for the database, Redis, RabbitMQ and JWT signing.

## API

Authenticate with `Authorization: Bearer <token>`. Public customer registration and login use `POST /api/v1/auth/register` and `POST /api/v1/auth/login` with email and password. Registration grants only the customer role. Provision privileged accounts through a trusted administrative process or the isolated evaluation endpoint.

| Endpoint | Purpose |
| --- | --- |
| POST /api/orders | Customer creates an order with an Idempotency-Key |
| POST /api/orders/{id}/status | Authorized state transition |
| GET /api/orders/{id} | Read an authorized order |
| POST /api/riders/{id}/location | Rider heartbeat and coordinates |
| GET /api/riders/{id}/offers | Pending offers for a rider |
| POST /api/riders/{id}/offers/{offerId}/accept | Accept a live offer |
| GET /api/orders/{id}/track | Authenticated SSE tracking stream |
| POST /api/payments/webhook | Signed payment event |
| POST /api/support/ask | Grounded order support |
| GET /api/restaurants/{id}/menu | Available menu items |
| POST /api/restaurants/{id}/menu | Restaurant owner or admin creates a menu item |
| PUT /api/restaurants/{id}/location | Restaurant owner or admin sets pickup coordinates with `{"lat":13.08,"lng":80.27}` |
| POST /api/eval/actors | Optional assessment actor provisioning |

Create an order with a menu item returned by the menu endpoint. Delivery coordinates enable tracking ETA. Dispatch searches around the restaurant pickup location. Evaluation restaurants receive a pickup location from the `near` field. Legacy restaurants without a pickup location use the delivery coordinates as a fallback.

```json
{"restaurantId":"<uuid>","items":[{"menuItemId":"<uuid>","quantity":1}],"deliveryLat":13.0827,"deliveryLng":80.2707}
```

A repeated identical request with the same customer and key returns the original order. A changed request with the same key returns 409. Prices come from the stored menu.

The evaluation request is `{"riders":2,"restaurants":1,"customers":1,"near":{"lat":13.0827,"lng":80.2707},"rider_capacity":2}`. Each restaurant receives an available Tomato pizza menu item. The response contains rider, restaurant and customer IDs and JWTs.

For test logins, use those generated JWTs directly. The evaluation endpoint does not return passwords. For a customer password login, register a new account first. No shared test password is committed.

## Payment and tracking

Send `{"id":"event-id","type":"payment.succeeded","data":{"order_id":"<uuid>","amount":199.00}}` to the webhook. Sign the exact transmitted body using HMAC-SHA256 with the webhook secret and the bytes of `<unix seconds>.<raw body>`. Send `X-Signature: t=<unix seconds>,v1=<hex digest>`. The amount must match the order total. Identical event replays are acknowledged without reapplying payment, and conflicting event IDs are rejected. Acceptance requires successful payment.

Use an SSE client with the customer bearer token, for example `curl -N -H "Authorization: Bearer <token>" http://localhost:8080/api/orders/<id>/track`. The stream sends an initial snapshot and status, assignment and location updates. ETA uses straight-line distance and a configurable average speed.

## Support

Send `{"orderId":"<uuid>","question":"Why is it late?"}` to /api/support/ask. Only the owning customer or an admin can access the order. Delay classification uses persisted events and thresholds.

Set `SUPPORT_AI_ENABLED=true` and `OPENAI_API_KEY` to enable model tool selection through the OpenAI Responses API. The model chooses a read-only tool and the server renders the answer from authorized order data. The model receives the question, and its generated prose is never returned. Without a key, leave AI disabled to use deterministic answers. Provider failures fall back to those answers. The default model is configurable with `SUPPORT_AI_MODEL`.

## Tests and simulation

```powershell
.\mvnw.cmd verify
```

The test suite uses H2 and mocks for external services. Passing it does not establish live PostgreSQL locking, Redis GEO or RabbitMQ behavior.

For an isolated running stack with evaluation enabled, set the same webhook secret in your shell and run Python 3:

```powershell
$env:PAYMENT_WEBHOOK_SECRET = "whsec_aiopen_r2_test"
python scripts/simulate.py --orders 200 --riders 100 --seconds 120
```

The simulator provisions actors, sends moving rider pings, creates and pays orders, and accepts and completes offers. It reports errors and duplicate assignments. Actor provisioning uses BCrypt and is outside the timed run. Use `--allow-remote` only for an isolated deployment you own. The script creates persistent test data.

## Deployment

Build the Dockerfile on a host with persistent PostgreSQL, Redis and RabbitMQ or use the Compose stack on a server. Configure the environment variables in .env.example through a secret store. The production profile accepts managed service addresses and TLS settings. Configure HTTPS at the ingress, expose only the app, keep data services private, and verify /actuator/health and /docs externally. Set the assessment flags and secret only on the isolated assessment deployment. Keep the host running through the required assessment period.

See [ARCHITECTURE.md](ARCHITECTURE.md) for concurrency and failure behavior. A public deployment URL must be verified separately from local tests.

## Feature status

| Area | Status |
| --- | --- |
| JWT roles, validation, errors, OpenAPI | Implemented and covered by tests |
| Order transitions and idempotency | Implemented and covered by tests |
| Redis GEO and 60-second heartbeat | Implemented, live Redis verification pending |
| Queue dispatch, offer expiry and capacity locks | Implemented, H2 race tests pass; PostgreSQL and RabbitMQ load verification pending |
| SSE and ETA | Implemented, live connection verification pending |
| Signed payment webhook | Implemented and covered by tests |
| Grounded support and delay classification | Implemented, model tool selection requires an API key |
| Simulator and public hosting | Simulator included, live run and hosting pending |
| Rate limiting | Implemented for public endpoints |

## AI usage log

AI assistance was used to review the implementation, improve dispatch retry and restaurant setup, add optional support tool calling and simulation, and revise documentation. The running support feature calls a model only when explicitly enabled with an API key. Review the code and verify your understanding before making the assessment's authorship declaration.
