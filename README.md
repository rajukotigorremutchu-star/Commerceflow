# Commerceflow

[![CI](https://github.com/rajukotigorremutchu-star/Commerceflow/actions/workflows/ci.yml/badge.svg)](https://github.com/rajukotigorremutchu-star/Commerceflow/actions/workflows/ci.yml)

A checkout and order-processing app that stays correct when buyers race for the last item, clicks are duplicated,
payments time out or the app crashes half way.

## What is real and what is simulated

| Part | Status |
|---|---|
| Products, carts, stock, orders, failure recovery | Real, in Spring Boot with PostgreSQL and Redis |
| Payments | **Simulated.** No money moves. The payment method in the request decides the result |
| Products in the catalog | Made-up sample data |
| Web interface | Real, in React and TypeScript |
| Login, shipping, AWS deployment | Not built yet |

## Run it

Needs Docker. From the project folder:

```bash
cp .env.example .env
```

Set a password in `.env`, then:

```bash
docker compose up -d --build --wait
```

Open http://localhost:3000. The API is on port 8080.

Try to break it. This needs Python 3.9+ and buys all stock of the product `LE-001`:

```bash
python3 tools/checkout_checker.py
```

Run the Java tests (needs JDK 21 and Docker):

```bash
cd checkout-service && ./mvnw test
```

Web tests (needs Node 22.12+):

```bash
cd web && npm ci && npm test
```

For live reload while changing the pages, run `npm run dev` in `web` and open http://localhost:5173.

Stop everything, keeping the data: `docker compose down`.

## API

| Request | Purpose |
|---|---|
| `GET /api/products?page=&size=`, `GET /api/products/{id}` | Browse |
| `GET /api/carts/{cartId}` | View a cart. The client picks a random UUID |
| `PUT` or `DELETE /api/carts/{cartId}/items/{productId}` | Set a quantity (`{"quantity": 2}`) or remove an item |
| `POST /api/checkout` | Buy the cart. Needs an `Idempotency-Key` header (UUID) |
| `GET /api/orders/{id}` | Track an order |
| `GET /actuator/health/liveness`, `/readiness` | Health checks |

Checkout body: `{"cartId": "<uuid>", "paymentMethod": "SIMULATED_APPROVE"}`. The other methods are
`SIMULATED_DECLINE`, `SIMULATED_TIMEOUT` (charged, answer lost) and `SIMULATED_TIMEOUT_DECLINE`.

Checkout answers 201 paid, 202 payment pending, 402 declined, 409 not enough stock or cart problem, 422 key reused for a
different request, 503 a data store is down. Through the web port, 429 means too many requests.

## How checkout works

1. One transaction saves the order as pending and reserves stock.
2. Payment is called with no transaction open, so a slow payment holds no database locks.
3. Bought items leave the cart, then a second transaction settles the order and its stock.

| Problem | What prevents it |
|---|---|
| Two buyers take the last item | One conditional `UPDATE` checks and takes the stock; a `CHECK` constraint backs it up |
| The same click is sent twice | `idempotency_key` is unique, and a repeat returns the same order |
| One cart is bought twice with different keys | A unique index allows one pending order per cart, and the cart is re-read after claiming it |
| The payment answer is lost, or the app crashes | The order stays pending with its stock held, and a job finds the final answer later |
| Two checkouts deadlock | Stock rows are always locked in product id order |

## Design choices

- **One app with modules, not microservices:** manageable for one developer, and stock and orders share a transaction.
- **PostgreSQL** is the source of truth. **Flyway** owns the schema.
- **Redis** holds carts, which are short-lived and expire after 7 days, plus a marker per paid order.
- **Python** is the outside attacker. It uses only the public API.

## Web interface

Checkout saves its idempotency key in the browser before sending. If the answer is lost, the cart locks and **Retry
checkout** sends the same key, even after a page reload, so the customer cannot pay twice. Nginx serves the pages and
forwards `/api`, so the browser uses one origin and health endpoints stay off the web port.

## Logs

Each API request gets an `X-Request-Id`, which is in the response and on its log lines. Docker Compose logs JSON; running
from Maven logs plain text.

```bash
docker compose logs app
```

## AWS

Not deployed. [docs/AWS.md](docs/AWS.md) compares options and costs and has a plan.

## Known limits

- No login: anyone who knows a cart or order UUID can use it.
- If Redis fails right after a payment, the order shows as pending until Redis is back.
- Health details are visible to anyone who can reach the app, which listens on localhost only.
- No performance numbers are claimed, because none have been measured.
