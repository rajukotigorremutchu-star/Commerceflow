package com.commerceflow.checkoutservice.inventory;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class InventoryStore {

	private final JdbcClient jdbc;

	InventoryStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * Moves stock from available to reserved. Checking and updating in one statement means two
	 * buyers can never both take the last item: Postgres locks the row and re-checks the condition.
	 * @return false if there is not enough stock
	 */
	public boolean reserve(long productId, int quantity) {
		return jdbc.sql("""
				update inventory set available = available - :quantity, reserved = reserved + :quantity
				where product_id = :productId and available >= :quantity
				""").param("productId", productId).param("quantity", quantity).update() == 1;
	}

	/** Payment succeeded: the reserved stock is sold. */
	public void commit(long productId, int quantity) {
		jdbc.sql("update inventory set reserved = reserved - :quantity where product_id = :productId")
			.param("productId", productId)
			.param("quantity", quantity)
			.update();
	}

	/** Payment failed: the reserved stock can be sold again. */
	public void release(long productId, int quantity) {
		jdbc.sql("""
				update inventory set available = available + :quantity, reserved = reserved - :quantity
				where product_id = :productId
				""").param("productId", productId).param("quantity", quantity).update();
	}

}
