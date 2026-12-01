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

## Remaining
- Stage 4: settle orders left pending by a payment timeout or a crash, whose stock stays reserved today; a second key
  for the same cart can place a second order; adding to a cart during its checkout can lose that item.
- Stage 5: more tests, the app itself in Docker Compose, Python concurrency checker.
- React + TypeScript interface (Node is not installed yet).
- Stage 6: GitHub Actions, logging, README. Stage 7: AWS approach with costs. Stage 8: final push.

## Decisions
- One Spring Boot app split into modules, not microservices: manageable for one developer.
- Postgres is the source of truth; `available`/`reserved` stock has CHECK constraints against going negative.
- Reserving stock will be one atomic conditional UPDATE. Redis will hold carts only.
- Payment will be a simulator, not a real integration.
- Money is whole cents, a single currency. Flyway owns the schema; Hibernate only validates it.
- Order and idempotency tables arrive with checkout, so each migration ships with the code that uses it.
- Carts use a client-chosen UUID and no login, so knowing the id is the only key. Prices come from Postgres on every
  read; a cart reserves no stock.
- PR #1 (draft) targets `main`. Use a regular merge, not a squash.
- Checkout is three steps: save order and reserve stock, call payment with no transaction open, settle. Only a pending
  order can be settled, so stock moves at most once.
- The idempotency key is a unique column on `orders`, not a separate table. Short stock rolls the order back, so the
  same key can be retried. A declined key keeps returning the declined order; paying again needs a new key.

## Run it
1. Start Docker Desktop. If there is no `.env` yet: `cp .env.example .env` and set a password.
2. `docker compose up -d --wait`
3. `cd checkout-service && JAVA_HOME=$(/usr/libexec/java_home -v 21) ./mvnw spring-boot:run`
4. `curl localhost:8080/api/products`

Tests (Docker must be running): `JAVA_HOME=$(/usr/libexec/java_home -v 21) ./mvnw test`

## Exact next step
Stage 4: a scheduled job that asks the payment simulator about old pending orders, then marks them paid or releases
their stock.
