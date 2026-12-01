package com.commerceflow.checkoutservice.cart;

import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The client picks a random UUID as its cart id. There is no login yet, so knowing the id is the only key. */
@RestController
@RequestMapping("/api/carts/{cartId}")
class CartController {

	private final CartService carts;

	CartController(CartService carts) {
		this.carts = carts;
	}

	@GetMapping
	CartView get(@PathVariable UUID cartId) {
		return carts.get(cartId);
	}

	/** Sets the quantity rather than adding to it, so a retried request has no extra effect. */
	@PutMapping("/items/{productId}")
	CartView put(@PathVariable UUID cartId, @PathVariable long productId, @Valid @RequestBody ItemRequest request) {
		return carts.put(cartId, productId, request.quantity());
	}

	@DeleteMapping("/items/{productId}")
	CartView remove(@PathVariable UUID cartId, @PathVariable long productId) {
		return carts.remove(cartId, productId);
	}

	record ItemRequest(@NotNull @Min(1) @Max(99) Integer quantity) {
	}

}
