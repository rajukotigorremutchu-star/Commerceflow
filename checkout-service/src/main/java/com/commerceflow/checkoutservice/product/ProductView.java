package com.commerceflow.checkoutservice.product;

/** What the API returns. Kept apart from the entity so the schema can change without breaking clients. */
public record ProductView(Long id, String sku, String name, String description, long priceCents, int available) {
}
