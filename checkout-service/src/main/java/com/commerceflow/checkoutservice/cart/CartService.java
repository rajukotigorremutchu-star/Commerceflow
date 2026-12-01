package com.commerceflow.checkoutservice.cart;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.commerceflow.checkoutservice.product.ProductRepository;
import com.commerceflow.checkoutservice.product.ProductView;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class CartService {

	private final CartStore store;

	private final ProductRepository products;

	CartService(CartStore store, ProductRepository products) {
		this.store = store;
		this.products = products;
	}

	public CartView get(UUID cartId) {
		Map<Long, Integer> quantities = store.find(cartId);
		List<ProductView> found = quantities.isEmpty() ? List.of() : products.findActiveByIds(quantities.keySet());
		List<CartView.Line> lines = found.stream().map((p) -> {
			int quantity = quantities.get(p.id());
			return new CartView.Line(p.id(), p.sku(), p.name(), p.priceCents(), quantity,
					Math.multiplyExact(p.priceCents(), quantity), p.available());
		}).toList();
		Set<Long> foundIds = found.stream().map(ProductView::id).collect(Collectors.toSet());
		List<Long> unavailable = quantities.keySet().stream().filter((id) -> !foundIds.contains(id)).toList();
		long total = lines.stream().mapToLong(CartView.Line::lineTotalCents).sum();
		return new CartView(cartId, lines, total, unavailable);
	}

	public CartView put(UUID cartId, long productId, int quantity) {
		if (products.findActiveById(productId).isEmpty()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product " + productId + " not found");
		}
		store.put(cartId, productId, quantity);
		return get(cartId);
	}

	CartView remove(UUID cartId, long productId) {
		store.remove(cartId, productId);
		return get(cartId);
	}

	/** Leaves anything added while the order was being paid for. */
	public void removePurchased(UUID cartId, UUID orderId, Map<Long, Integer> bought) {
		store.removePurchased(cartId, orderId, bought);
	}

	/** Quantities by product id, without prices. */
	public Map<Long, Integer> quantities(UUID cartId) {
		return store.find(cartId);
	}

}
