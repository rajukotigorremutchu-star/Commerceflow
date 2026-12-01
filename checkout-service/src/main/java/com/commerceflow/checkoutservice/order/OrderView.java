package com.commerceflow.checkoutservice.order;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record OrderView(UUID id, OrderStatus status, long totalCents, Instant createdAt, List<Item> items,
		List<Event> events) {

	public record Item(long productId, String name, long unitPriceCents, int quantity) {
	}

	public record Event(OrderStatus status, Instant at) {
	}

}
