# Project status

Last updated: 2026-11-30. Branch: `claude/project-thread-2ak8ao`.

## Completed (verified)
- Stage 1: reviewed existing files. Stage 2: MVP agreed.
- Password moved to a git-ignored `.env` (template: `.env.example`); ports bound to localhost only.
- Flyway schema for products and inventory, plus made-up sample products.
- `GET /api/products` (paged) and `GET /api/products/{id}`: 5 API tests and the context-load test pass on
  Testcontainers Postgres. Also run by hand against the Compose Postgres: list and 404 responses checked.
- Redis cart: `GET /api/carts/{cartId}`, `PUT/DELETE /api/carts/{cartId}/items/{productId}`, 7-day expiry reset on
  every change. 8 API tests pass on Testcontainers Redis and Postgres (14 tests in total). By hand with Redis stopped:
  cart calls return 503, products still return 200, and the cart was intact after Redis restarted.
- Checkout: `POST /api/checkout` with an `Idempotency-Key` header; `GET /api/orders/{id}` with a status timeline. 10 API
  tests (24 in total) cover approved, declined and unknown payments, short stock, duplicate and concurrent checkouts.
  The checkout tests were run 5 more times with no failures, and fail when the stock check or the duplicate-key guard
  is removed. Approved, repeated and declined checkouts and tracking were also run by hand.
- Stage 4 failure cases: a job (every 30s, orders at least 1 minute old) settles orders left pending; a cart can have one
  checkout in progress; items added during checkout stay in the cart. 37 tests pass. The checkout and recovery tests
  were run 5 more times with no failures, and fail when the one-pending-order index, the cart re-read or the
  once-per-order cart marker is removed. By hand: payment answers lost, app killed with `kill -9`, and after restart
  the job settled one order as paid and released the other's stock.

## Remaining
- Stage 5: more tests, the app itself in Docker Compose, Python concurrency checker.
- React + TypeScript interface (Node is not installed yet).
- Stage 6: GitHub Actions, logging, README. Stage 7: AWS approach with costs. Stage 8: final push.

## Decisions
- One Spring Boot app split into modules, not microservices: manageable for one developer.
- Postgres is the source of truth; `available`/`reserved` stock has CHECK constraints against going negative.
- Reserving stock is one atomic conditional UPDATE. Redis holds carts, plus a short-lived marker per paid order.
- Payment is a simulator, not a real integration. Its `simulated_payments` table stands in for a provider's ledger.
- Money is whole cents, a single currency. Flyway owns the schema; Hibernate only validates it.
- Order and idempotency tables arrive with checkout, so each migration ships with the code that uses it.
- Carts use a client-chosen UUID and no login, so knowing the id is the only key. Prices come from Postgres on every
  read; a cart reserves no stock.
- PR #1 (draft) targets `main`. Use a regular merge, not a squash.
- Checkout is three steps: save order and reserve stock, call payment with no transaction open, settle. Only a pending
  order can be settled, so stock moves at most once.
- The idempotency key is a unique column on `orders`, not a separate table. Short stock rolls the order back, so the
  same key can be retried. A declined key keeps returning the declined order; paying again needs a new key.
- An approved order's items leave the cart before the order stops being pending, and a new checkout re-reads the cart
  after claiming it. That order of steps is what stops the same cart being bought twice.
- If Redis is down right after payment, the order stays pending and the job finishes it later.
- The job asks the payment side for the final answer. A charge that never arrived is cancelled so it cannot succeed late.

## Run it
1. Start Docker Desktop. If there is no `.env` yet: `cp .env.example .env` and set a password.
2. `docker compose up -d --wait`
3. `cd checkout-service && JAVA_HOME=$(/usr/libexec/java_home -v 21) ./mvnw spring-boot:run`
4. `curl localhost:8080/api/products`

Tests (Docker must be running): `JAVA_HOME=$(/usr/libexec/java_home -v 21) ./mvnw test`

## Exact next step
Stage 5: a Dockerfile and Compose service for the app, then the Python concurrency checker.
