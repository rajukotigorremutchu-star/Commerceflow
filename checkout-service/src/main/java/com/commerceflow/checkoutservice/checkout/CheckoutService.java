package com.commerceflow.checkoutservice.checkout;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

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

import org.springframework.beans.factory.annotation.Value;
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

	private final Duration pendingMinAge;

	CheckoutService(CartService carts, OrderStore orders, InventoryStore inventory, PaymentGateway payments,
			TransactionTemplate tx, @Value("${commerceflow.pending-orders.min-age}") Duration pendingMinAge) {
		this.carts = carts;
		this.orders = orders;
		this.inventory = inventory;
		this.payments = payments;
		this.tx = tx;
		this.pendingMinAge = pendingMinAge;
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
			return orders.findByKey(key)
				.map((e) -> replay(e, cartId, method))
				.orElseThrow(() -> conflict("A checkout for this cart is already in progress"));
		}

		log.info("Order created, stock reserved: orderId={} totalCents={}", orderId, cart.totalCents());
		complete(orderId, cartId, charge(orderId, cart.totalCents(), method));
		return view(orderId);
	}

	/** Finishes orders whose payment answer was lost, or whose checkout crashed half way. */
	void settlePendingOrders() {
		for (OrderStore.Pending pending : orders.findPendingOlderThan(pendingMinAge)) {
			try {
				complete(pending.orderId(), pending.cartId(), payments.resolve(pending.orderId()));
			}
			catch (RuntimeException ex) {
				log.error("Could not settle pending order, will retry: orderId={}", pending.orderId(), ex);
			}
		}
	}

	private void complete(UUID orderId, UUID cartId, PaymentResult result) {
		if (result == PaymentResult.UNKNOWN) {
			// Stay pending and keep the stock: releasing it could oversell if the charge went through.
			log.warn("Payment outcome unknown, order stays pending: orderId={}", orderId);
			return;
		}
		// The cart is emptied before the order stops being pending. The next checkout of this cart
		// therefore cannot start until the bought items are gone from it.
		if (result == PaymentResult.APPROVED && !removeFromCart(orderId, cartId)) {
			return;
		}
		settle(orderId, result == PaymentResult.APPROVED ? OrderStatus.PAID : OrderStatus.PAYMENT_FAILED);
	}

	private boolean reserve(UUID orderId, UUID key, CartView cart, PaymentMethod method) {
		List<OrderView.Item> items = cart.items()
			.stream()
			.map((l) -> new OrderView.Item(l.productId(), l.name(), l.unitPriceCents(), l.quantity()))
			.toList();
		if (!orders.insert(orderId, key, cart.cartId(), method, cart.totalCents(), items)) {
			return false;
		}
		// The cart was read before this order claimed it, so another checkout may have emptied it since.
		Map<Long, Integer> expected = items.stream()
			.collect(Collectors.toMap(OrderView.Item::productId, OrderView.Item::quantity));
		if (!expected.equals(carts.quantities(cart.cartId()))) {
			throw conflict("The cart changed during checkout, please try again");
		}
		// Items are sorted by product id, so concurrent checkouts lock rows in the same order and cannot deadlock.
		for (OrderView.Item item : items) {
			if (!inventory.reserve(item.productId(), item.quantity())) {
				// Rolls back the order and every earlier reservation, so the key can be retried.
				log.info("Checkout rejected, not enough stock: productId={} quantity={}", item.productId(), item.quantity());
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
			log.info("Settling order: orderId={} status={}", orderId, status);
			for (OrderView.Item item : view(orderId).items()) {
				if (status == OrderStatus.PAID) {
					inventory.commit(item.productId(), item.quantity());
				}
				else {
					inventory.release(item.productId(), item.quantity());
				}
			}
		});
	}

	private boolean removeFromCart(UUID orderId, UUID cartId) {
		try {
			carts.removePurchased(cartId, orderId, view(orderId).items()
				.stream()
				.collect(Collectors.toMap(OrderView.Item::productId, OrderView.Item::quantity)));
			return true;
		}
		catch (DataAccessException ex) {
			log.warn("Paid, but the cart could not be updated; order stays pending for retry: orderId={}", orderId, ex);
			return false;
		}
	}

	private OrderView replay(OrderStore.Existing existing, UUID cartId, PaymentMethod method) {
		if (!existing.cartId().equals(cartId) || existing.method() != method) {
			throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
					"Idempotency-Key was already used for a different request");
		}
		log.info("Duplicate checkout, returning existing order: orderId={}", existing.orderId());
		return view(existing.orderId());
	}

	private OrderView view(UUID orderId) {
		return orders.find(orderId).orElseThrow();
	}

	private static ResponseStatusException conflict(String detail) {
		return new ResponseStatusException(HttpStatus.CONFLICT, detail);
	}

}
