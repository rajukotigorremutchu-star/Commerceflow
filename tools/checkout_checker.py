#!/usr/bin/env python3
"""Attacks a running Commerceflow app with concurrent checkouts and checks its promises.

Uses only the public API and the Python standard library (3.9+). Payments are simulated.
It BUYS ALL remaining stock of the chosen product, and assumes nobody else is buying it.

    python3 tools/checkout_checker.py --sku LE-001
"""
import argparse
import json
import sys
import threading
import urllib.error
import urllib.request
import uuid
from collections import Counter
from concurrent.futures import ThreadPoolExecutor

MAX_STOCK = 50  # refuse to start hundreds of threads by accident


class Api:
    def __init__(self, base_url):
        self.base_url = base_url.rstrip("/")

    def call(self, method, path, body=None, headers=None):
        """Returns (status, parsed JSON body)."""
        request = urllib.request.Request(
            self.base_url + path,
            method=method,
            data=None if body is None else json.dumps(body).encode(),
            headers={"Content-Type": "application/json", **(headers or {})},
        )
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                return response.status, json.load(response)
        except urllib.error.HTTPError as error:
            raw = error.read()
            try:
                return error.code, json.loads(raw)
            except ValueError:
                return error.code, {}

    def expect(self, method, path, body=None):
        status, data = self.call(method, path, body)
        if status != 200:
            sys.exit(f"Setup failed: {method} {path} returned {status}: {data}")
        return data

    def find_product(self, sku):
        page = 0
        while True:
            data = self.expect("GET", f"/api/products?size=100&page={page}")
            for product in data["items"]:
                if product["sku"] == sku:
                    return product
            page += 1
            if page * 100 >= data["totalItems"]:
                sys.exit(f"No product with SKU {sku}")

    def available(self, product_id):
        return self.expect("GET", f"/api/products/{product_id}")["available"]

    def new_cart(self, product_id):
        cart_id = str(uuid.uuid4())
        self.expect("PUT", f"/api/carts/{cart_id}/items/{product_id}", {"quantity": 1})
        return cart_id

    def checkout(self, cart_id, key, method="SIMULATED_APPROVE"):
        return self.call("POST", "/api/checkout", {"cartId": cart_id, "paymentMethod": method}, {"Idempotency-Key": key})


class StockWatcher:
    """Keeps reading stock while a scenario runs, to catch a negative value that later recovers."""

    def __init__(self, api, product_id):
        self.lowest = api.available(product_id)
        self._api, self._product_id = api, product_id
        self._stop = threading.Event()
        self._error = None
        self._thread = threading.Thread(target=self._watch)

    def _watch(self):
        try:
            while not self._stop.wait(0.005):
                self.lowest = min(self.lowest, self._api.available(self._product_id))
        except BaseException as error:  # reported on exit, never ignored
            self._error = error

    def __enter__(self):
        self._thread.start()
        return self

    def __exit__(self, *_):
        self._stop.set()
        self._thread.join()
        if self._error:
            raise RuntimeError(f"Stock watcher failed: {self._error}")


def run_together(tasks):
    barrier = threading.Barrier(len(tasks))

    def run(task):
        barrier.wait()
        return task()

    with ThreadPoolExecutor(max_workers=len(tasks)) as pool:
        return list(pool.map(run, tasks))


def statuses(results):
    return dict(Counter(status for status, _ in results))


def main():
    parser = argparse.ArgumentParser(description="Checks checkout under concurrency. Buys all stock of one product.")
    parser.add_argument("--base-url", default="http://localhost:8080")
    parser.add_argument("--sku", default="LE-001")
    parser.add_argument("--extra-buyers", type=int, default=15, help="buyers beyond the available stock")
    args = parser.parse_args()
    if args.extra_buyers < 1:
        parser.error("--extra-buyers must be at least 1")

    api = Api(args.base_url)
    product = api.find_product(args.sku)
    product_id, stock = product["id"], product["available"]
    if not 2 <= stock <= MAX_STOCK:
        sys.exit(f"{args.sku} has {stock} in stock; this check needs 2 to {MAX_STOCK}")
    print(f"{args.sku}: {stock} in stock")
    failures = []

    def check(name, passed, detail):
        print(f"{'PASS' if passed else 'FAIL'}  {name}: {detail}")
        if not passed:
            failures.append(name)

    carts = [api.new_cart(product_id) for _ in range(stock)]
    results = run_together([lambda c=c: api.checkout(c, str(uuid.uuid4()), "SIMULATED_DECLINE") for c in carts])
    check("declined payments are reported", statuses(results) == {402: stock}, statuses(results))
    left = api.available(product_id)
    check("declined payments release stock", left == stock, f"{left} of {stock} left")

    cart, key = api.new_cart(product_id), str(uuid.uuid4())
    results = run_together([lambda: api.checkout(cart, key)] * 10)
    order_ids = {body.get("id") for _, body in results}
    check("10 duplicates share one order", len(order_ids) == 1 and None not in order_ids
          and set(statuses(results)) <= {201, 202}, f"{len(order_ids)} order(s), statuses {statuses(results)}")
    status, body = api.call("GET", f"/api/orders/{next(iter(order_ids))}")
    check("the duplicated order is paid", body.get("status") == "PAID", f"{status} {body.get('status')}")
    left = api.available(product_id)
    check("duplicates take stock once", left == stock - 1, f"{left} of {stock} left")

    buyers = left + args.extra_buyers
    carts = [api.new_cart(product_id) for _ in range(buyers)]
    with StockWatcher(api, product_id) as watcher:
        results = run_together([lambda c=c: api.checkout(c, str(uuid.uuid4())) for c in carts])
    final = api.available(product_id)
    check("no overselling", statuses(results) == {201: left, 409: args.extra_buyers},
          f"{buyers} buyers for {left} items, statuses {statuses(results)}")
    check("stock ends at zero", final == 0, f"{final} left")
    check("stock never seen negative", min(watcher.lowest, final) >= 0, f"lowest seen {min(watcher.lowest, final)}")

    print("All checks passed" if not failures else f"{len(failures)} check(s) failed")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
