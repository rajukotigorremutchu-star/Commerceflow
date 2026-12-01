package com.commerceflow.checkoutservice.order;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.commerceflow.checkoutservice.payment.PaymentMethod;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
public class OrderStore {

	private final JdbcClient jdbc;

	OrderStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public record Pending(UUID orderId, UUID cartId) {
	}

	/** The request a key was first used for. */
	public record Existing(UUID orderId, UUID cartId, PaymentMethod method) {
	}

	public Optional<Existing> findByKey(UUID key) {
		return jdbc.sql("select id, cart_id, payment_method from orders where idempotency_key = :key")
			.param("key", key)
			.query((rs, n) -> new Existing(rs.getObject("id", UUID.class), rs.getObject("cart_id", UUID.class),
					PaymentMethod.valueOf(rs.getString("payment_method"))))
			.optional();
	}

	/**
	 * A second insert with the same key, or for a cart that already has a pending order, waits for
	 * the first transaction and then inserts nothing.
	 * @return false if the key is taken or the cart has a pending order
	 */
	public boolean insert(UUID id, UUID key, UUID cartId, PaymentMethod method, long totalCents,
			List<OrderView.Item> items) {
		int inserted = jdbc.sql("""
				insert into orders (id, idempotency_key, cart_id, payment_method, status, total_cents)
				values (:id, :key, :cartId, :method, 'PENDING_PAYMENT', :total)
				on conflict do nothing
				""")
			.param("id", id)
			.param("key", key)
			.param("cartId", cartId)
			.param("method", method.name())
			.param("total", totalCents)
			.update();
		if (inserted == 0) {
			return false;
		}
		for (OrderView.Item item : items) {
			jdbc.sql("""
					insert into order_items (order_id, product_id, name, unit_price_cents, quantity)
					values (:id, :productId, :name, :price, :quantity)
					""")
				.param("id", id)
				.param("productId", item.productId())
				.param("name", item.name())
				.param("price", item.unitPriceCents())
				.param("quantity", item.quantity())
				.update();
		}
		addEvent(id, OrderStatus.PENDING_PAYMENT);
		return true;
	}

	/**
	 * Only a pending order can be settled, so stock is moved at most once per order.
	 * @return false if it was already settled
	 */
	public boolean settle(UUID id, OrderStatus status) {
		boolean changed = jdbc.sql("update orders set status = :status where id = :id and status = 'PENDING_PAYMENT'")
			.param("status", status.name())
			.param("id", id)
			.update() == 1;
		if (changed) {
			addEvent(id, status);
		}
		return changed;
	}

	public List<Pending> findPendingOlderThan(Duration age) {
		return jdbc.sql("""
				select id, cart_id from orders
				where status = 'PENDING_PAYMENT' and created_at <= now() - make_interval(secs => :seconds)
				order by created_at
				""")
			.param("seconds", (double) age.toSeconds())
			.query((rs, n) -> new Pending(rs.getObject("id", UUID.class), rs.getObject("cart_id", UUID.class)))
			.list();
	}

	public Optional<OrderView> find(UUID id) {
		// Read the order before its events: a settlement in between can then only make the events newer
		// than the status, so a settled order never shows without its final event.
		return jdbc.sql("select status, total_cents, created_at from orders where id = :id")
			.param("id", id)
			.query((rs, n) -> new OrderView(id, OrderStatus.valueOf(rs.getString("status")),
					rs.getLong("total_cents"), rs.getObject("created_at", OffsetDateTime.class).toInstant(),
					List.of(), List.of()))
			.optional()
			.map((o) -> new OrderView(id, o.status(), o.totalCents(), o.createdAt(), findItems(id), findEvents(id)));
	}

	private List<OrderView.Item> findItems(UUID id) {
		return jdbc.sql("""
				select product_id, name, unit_price_cents, quantity from order_items
				where order_id = :id order by product_id
				""")
			.param("id", id)
			.query((rs, n) -> new OrderView.Item(rs.getLong("product_id"), rs.getString("name"),
					rs.getLong("unit_price_cents"), rs.getInt("quantity")))
			.list();
	}

	private List<OrderView.Event> findEvents(UUID id) {
		return jdbc.sql("select status, created_at from order_events where order_id = :id order by id")
			.param("id", id)
			.query((rs, n) -> new OrderView.Event(OrderStatus.valueOf(rs.getString("status")),
					rs.getObject("created_at", OffsetDateTime.class).toInstant()))
			.list();
	}

	private void addEvent(UUID id, OrderStatus status) {
		jdbc.sql("insert into order_events (order_id, status) values (:id, :status)")
			.param("id", id)
			.param("status", status.name())
			.update();
	}

}
