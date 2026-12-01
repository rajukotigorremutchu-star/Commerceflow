package com.commerceflow.checkoutservice.checkout;

import java.net.URI;
import java.util.UUID;

import com.commerceflow.checkoutservice.order.OrderView;
import com.commerceflow.checkoutservice.payment.PaymentMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
class CheckoutController {

	private final CheckoutService checkout;

	CheckoutController(CheckoutService checkout) {
		this.checkout = checkout;
	}

	/** The client makes one key per purchase attempt and re-sends the same key when it retries. */
	@PostMapping("/api/checkout")
	ResponseEntity<OrderView> checkout(@RequestHeader("Idempotency-Key") UUID key,
			@Valid @RequestBody CheckoutRequest request) {
		OrderView order = checkout.checkout(key, request.cartId(), request.paymentMethod());
		HttpStatus status = switch (order.status()) {
			case PAID -> HttpStatus.CREATED;
			case PAYMENT_FAILED -> HttpStatus.PAYMENT_REQUIRED;
			case PENDING_PAYMENT -> HttpStatus.ACCEPTED;
		};
		return ResponseEntity.status(status).location(URI.create("/api/orders/" + order.id())).body(order);
	}

	record CheckoutRequest(@NotNull UUID cartId, @NotNull PaymentMethod paymentMethod) {
	}

}
