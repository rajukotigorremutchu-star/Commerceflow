package com.commerceflow.checkoutservice.checkout;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.commerceflow.checkoutservice.cart.CartService;
import com.commerceflow.checkoutservice.cart.CartView;
import com.commerceflow.checkoutservice.inventory.InventoryStore;
import com.commerceflow.checkoutservice.order.OrderStatus;
import com.commerceflow.checkoutservice.order.OrderStore;
import com.commerceflow.checkoutservice.order.OrderView;
import com.commerceflow.checkoutservice.payment.PaymentGateway;
import com.commerceflow.checkoutservice.payment.PaymentMethod;
import com.commerceflow.checkoutservice.payment.PaymentResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * Checkout in three steps: (1) save the order and reserve stock in one transaction, (2) call
 * payment with no transaction open, (3) settle the order and stock in a second transaction. A slow
 * payment call therefore never holds database locks.
 */
@Service
class CheckoutService {

	private static final Logger log = LoggerFactory.getLogger(CheckoutService.class);

	private final CartService carts;

	private final OrderStore orders;

	private final InventoryStore inventory;

	private final PaymentGateway payments;

	private final TransactionTemplate tx;

	CheckoutService(CartService carts, OrderStore orders, InventoryStore inventory, PaymentGateway payments,
			TransactionTemplate tx) {
		this.carts = carts;
		this.orders = orders;
		this.inventory = inventory;
		this.payments = payments;
		this.tx = tx;
	}

	OrderView checkout(UUID key, UUID cartId, PaymentMethod method) {
		Optional<OrderStore.Existing> existing = orders.findByKey(key);
		if (existing.isPresent()) {
			return replay(existing.get(), cartId, method);
		}
		CartView cart = carts.get(cartId);
		if (!cart.unavailableProductIds().isEmpty()) {
			throw conflict("No longer available: products " + cart.unavailableProductIds());
		}
		if (cart.items().isEmpty()) {
			// A duplicate may have finished and cleared the cart since the first look.
			return orders.findByKey(key)
				.map((e) -> replay(e, cartId, method))
				.orElseThrow(() -> conflict("Cart is empty"));
		}

		UUID orderId = UUID.randomUUID();
		boolean created = Boolean.TRUE.equals(tx.execute((status) -> reserve(orderId, key, cart, method)));
		if (!created) {
			return replay(orders.findByKey(key).orElseThrow(), cartId, method);
		}

		PaymentResult result = charge(orderId, cart.totalCents(), method);
		if (result == PaymentResult.UNKNOWN) {
			// Stay pending and keep the stock: releasing it could oversell if the charge went through.
			log.warn("Payment outcome unknown, order stays pending: orderId={}", orderId);
			return view(orderId);
		}
		settle(orderId, result == PaymentResult.APPROVED ? OrderStatus.PAID : OrderStatus.PAYMENT_FAILED);
		if (result == PaymentResult.APPROVED) {
			clearCart(cartId);
		}
		return view(orderId);
	}

	private boolean reserve(UUID orderId, UUID key, CartView cart, PaymentMethod method) {
		List<OrderView.Item> items = cart.items()
			.stream()
			.map((l) -> new OrderView.Item(l.productId(), l.name(), l.unitPriceCents(), l.quantity()))
			.toList();
		if (!orders.insert(orderId, key, cart.cartId(), method, cart.totalCents(), items)) {
			return false;
		}
		// Items are sorted by product id, so concurrent checkouts lock rows in the same order and cannot deadlock.
		for (OrderView.Item item : items) {
			if (!inventory.reserve(item.productId(), item.quantity())) {
				// Rolls back the order and every earlier reservation, so the key can be retried.
				throw conflict("Not enough stock for " + item.name());
			}
		}
		return true;
	}

	private PaymentResult charge(UUID orderId, long totalCents, PaymentMethod method) {
		try {
			return payments.charge(orderId, totalCents, method);
		}
		catch (RuntimeException ex) {
			log.error("Payment call failed: orderId={}", orderId, ex);
			return PaymentResult.UNKNOWN;
		}
	}

	private void settle(UUID orderId, OrderStatus status) {
		tx.executeWithoutResult((ignored) -> {
			if (!orders.settle(orderId, status)) {
				return;
			}
			for (OrderView.Item item : view(orderId).items()) {
				if (status == OrderStatus.PAID) {
					inventory.commit(item.productId(), item.quantity());
				}
				else {
					inventory.release(item.productId(), item.quantity());
				}
			}
		});
		log.info("Order settled: orderId={} status={}", orderId, status);
	}

	private void clearCart(UUID cartId) {
		try {
			carts.clear(cartId);
		}
		catch (DataAccessException ex) {
			// The order is already paid, so a leftover cart must not fail the request.
			log.warn("Could not clear cart after payment: cartId={}", cartId, ex);
		}
	}

	private OrderView replay(OrderStore.Existing existing, UUID cartId, PaymentMethod method) {
		if (!existing.cartId().equals(cartId) || existing.method() != method) {
			throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
					"Idempotency-Key was already used for a different request");
		}
		return view(existing.orderId());
	}

	private OrderView view(UUID orderId) {
		return orders.find(orderId).orElseThrow();
	}

	private static ResponseStatusException conflict(String detail) {
		return new ResponseStatusException(HttpStatus.CONFLICT, detail);
	}

}
