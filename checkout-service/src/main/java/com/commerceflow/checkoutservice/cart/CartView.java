package com.commerceflow.checkoutservice.cart;

import java.util.List;
import java.util.UUID;

/**
 * Prices are read from Postgres on every request, so a cart never holds a stale price. Stock is
 * shown for information only: nothing is reserved until checkout.
 */
public record CartView(UUID cartId, List<Line> items, long totalCents, List<Long> unavailableProductIds) {

	public record Line(long productId, String sku, String name, long unitPriceCents, int quantity,
			long lineTotalCents, int available) {
	}

}
