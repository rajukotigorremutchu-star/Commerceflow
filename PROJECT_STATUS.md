# Project status

Last updated: 2026-11-30. PR #1 is merged into `main`.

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
- Stage 5: `docker compose up -d --build --wait` runs the app (non-root, health check), Postgres and Redis.
  `tools/checkout_checker.py` passed 4 runs against the Compose app and 1 against a fresh database. It failed as it
  should against three deliberately broken builds: no stock check, ignored idempotency key, stock not released.
- Stage 6: request ids and one log line per API request (JSON in Compose), liveness and readiness checks, README,
  GitHub Actions (Java tests; Compose plus checker). 40 tests pass. By hand: with Postgres stopped, API calls return
  503, readiness 503, liveness 200, and all recover; with Redis stopped, products and readiness stay 200.
- React + TypeScript interface in `web`, in Compose on http://localhost:3000 and in CI. 9 web tests pass. By hand in a
  browser: paid, declined and lost-answer checkouts; app stopped during checkout, page reloaded, retry then paid; phone
  width.
- CI passed on GitHub for stage 6 (run 46574454324).
- CI passed for the interface (run 46575800782).
- Stage 7: `docs/AWS.md` (options, costs, plan). `docker-compose.prod.yml` run locally: only Caddy published, HTTPS,
  health details hidden, rate limit of 10 requests a second per visitor. Nothing was created on AWS.
- Stage 8: full review before merging. It found that an order read during settlement could miss its final history
  entry; fixed by reading the order before its events.

## Remaining
- AWS deployment: deferred. Raj chose "later" on 2026-11-30; nothing was created. Suggested time: when interviews start,
  then delete it afterwards. Ask Raj before anything paid.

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
- Python's role: an outside attacker. It uses only the public API, so it can catch what in-process tests cannot.
- The web page keeps its idempotency key until it gets a definite answer, and locks the cart meanwhile.

## Run it
1. Start Docker Desktop. If there is no `.env` yet: `cp .env.example .env` and set a password.
2. Everything in Docker: `docker compose up -d --build --wait`
   Or, while changing code, stop the container and run the app with Maven (both use port 8080):
   `docker compose stop app && docker compose up -d --wait postgres redis`, then
   `cd checkout-service && JAVA_HOME=$(/usr/libexec/java_home -v 21) ./mvnw spring-boot:run`
3. `curl localhost:8080/api/products`
4. Concurrency check: `python3 tools/checkout_checker.py`. It buys all stock of LE-001; to restock:
   `docker compose exec postgres psql -U commerceflow -d commerceflow -c "update inventory set available = 5 where product_id = (select id from products where sku = 'LE-001')"`

Tests (Docker must be running): `JAVA_HOME=$(/usr/libexec/java_home -v 21) ./mvnw test`

## Exact next step
None required: the planned stages are done. When Raj wants to deploy, ask whether they have (or ever had) an AWS account
and whether they own a domain, then follow "Plan for option A" in `docs/AWS.md`.
