package com.commerceflow.checkoutservice.checkout;

import java.util.Map;
import java.util.UUID;

import com.commerceflow.checkoutservice.TestcontainersConfiguration;
import com.commerceflow.checkoutservice.cart.CartService;
import com.commerceflow.checkoutservice.order.OrderStatus;
import com.commerceflow.checkoutservice.order.OrderView;
import com.commerceflow.checkoutservice.payment.PaymentGateway;
import com.commerceflow.checkoutservice.payment.PaymentMethod;
import com.commerceflow.checkoutservice.payment.PaymentResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PaymentRecoveryTests {

	@Autowired
	CheckoutService checkout;

	@MockitoSpyBean
	CartService carts;

	@MockitoSpyBean
	PaymentGateway payments;

	@Autowired
	JdbcTemplate jdbc;

	long productId;

	long otherId;

	UUID cartId;

	UUID key;

	@BeforeEach
	void setUp() {
		productId = insert("RECOVERY-A");
		otherId = insert("RECOVERY-B");
		cartId = UUID.randomUUID();
		key = UUID.randomUUID();
		carts.put(cartId, productId, 2);
	}

	@AfterEach
	void cleanUp() {
		jdbc.update("delete from simulated_payments");
		jdbc.update("delete from order_events");
		jdbc.update("delete from order_items");
		jdbc.update("delete from orders");
		jdbc.update("delete from inventory where product_id in (select id from products where sku like 'RECOVERY-%')");
		jdbc.update("delete from products where sku like 'RECOVERY-%'");
	}

	@Test
	void lostApprovalIsSettledAsPaid() {
		OrderView order = checkout.checkout(key, cartId, PaymentMethod.SIMULATED_TIMEOUT);
		assertStock(8, 2);
		runJob();
		assertStatus(order, OrderStatus.PAID);
		assertStock(8, 0);
		assertThat(carts.quantities(cartId)).isEmpty();
	}

	@Test
	void lostDeclineReleasesStockAndKeepsTheCart() {
		OrderView order = checkout.checkout(key, cartId, PaymentMethod.SIMULATED_TIMEOUT_DECLINE);
		runJob();
		assertStatus(order, OrderStatus.PAYMENT_FAILED);
		assertStock(10, 0);
		assertThat(carts.quantities(cartId)).isEqualTo(Map.of(productId, 2));
	}

	@Test
	void chargeThatNeverArrivedIsCancelledAndCannotSucceedLater() {
		doThrow(new IllegalStateException("connection refused")).when(payments).charge(any(), anyLong(), any());
		OrderView order = checkout.checkout(key, cartId, PaymentMethod.SIMULATED_APPROVE);
		assertThat(order.status()).isEqualTo(OrderStatus.PENDING_PAYMENT);
		runJob();
		assertStatus(order, OrderStatus.PAYMENT_FAILED);
		assertStock(10, 0);
		doCallRealMethod().when(payments).charge(any(), anyLong(), any());
		assertThat(payments.charge(order.id(), 2000, PaymentMethod.SIMULATED_APPROVE))
			.isEqualTo(PaymentResult.DECLINED);
	}

	@Test
	void runningTheJobAgainChangesNothing() {
		OrderView order = checkout.checkout(key, cartId, PaymentMethod.SIMULATED_TIMEOUT);
		runJob();
		carts.put(cartId, productId, 1);
		runJob();
		assertStatus(order, OrderStatus.PAID);
		assertStock(8, 0);
		assertThat(carts.quantities(cartId)).isEqualTo(Map.of(productId, 1));
	}

	@Test
	void freshPendingOrdersAreLeftAlone() {
		OrderView order = checkout.checkout(key, cartId, PaymentMethod.SIMULATED_TIMEOUT);
		checkout.settlePendingOrders();
		assertStatus(order, OrderStatus.PENDING_PAYMENT);
	}

	@Test
	void oneBrokenOrderDoesNotBlockTheOthers() {
		OrderView broken = checkout.checkout(key, cartId, PaymentMethod.SIMULATED_TIMEOUT);
		UUID secondCart = UUID.randomUUID();
		carts.put(secondCart, productId, 1);
		OrderView fine = checkout.checkout(UUID.randomUUID(), secondCart, PaymentMethod.SIMULATED_TIMEOUT);
		doThrow(new IllegalStateException("provider down")).when(payments).resolve(broken.id());
		runJob();
		assertStatus(broken, OrderStatus.PENDING_PAYMENT);
		assertStatus(fine, OrderStatus.PAID);
	}

	@Test
	void pendingCartCannotBeCheckedOutAgainWithANewKey() {
		checkout.checkout(key, cartId, PaymentMethod.SIMULATED_TIMEOUT);
		assertThatThrownBy(() -> checkout.checkout(UUID.randomUUID(), cartId, PaymentMethod.SIMULATED_APPROVE))
			.isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("already in progress");
		assertStock(8, 2);
	}

	@Test
	void declinedCartCanBePaidWithANewKey() {
		checkout.checkout(key, cartId, PaymentMethod.SIMULATED_DECLINE);
		assertThat(checkout.checkout(UUID.randomUUID(), cartId, PaymentMethod.SIMULATED_APPROVE).status())
			.isEqualTo(OrderStatus.PAID);
		assertStock(8, 0);
	}

	@Test
	void itemsAddedDuringPaymentStayInTheCart() {
		doAnswer((call) -> {
			carts.put(cartId, otherId, 1);
			carts.put(cartId, productId, 3);
			return call.callRealMethod();
		}).when(payments).charge(any(), anyLong(), any());
		checkout.checkout(key, cartId, PaymentMethod.SIMULATED_APPROVE);
		assertThat(carts.quantities(cartId)).isEqualTo(Map.of(productId, 1, otherId, 1));
	}

	@Test
	void staleCartReadCannotBuyTheSameItemsTwice() {
		// The second checkout reads the cart, then the first one pays before the second saves its order.
		boolean[] raced = new boolean[1];
		doAnswer((call) -> {
			Object stale = call.callRealMethod();
			if (!raced[0]) {
				raced[0] = true;
				checkout.checkout(key, cartId, PaymentMethod.SIMULATED_APPROVE);
			}
			return stale;
		}).when(carts).get(cartId);
		assertThatThrownBy(() -> checkout.checkout(UUID.randomUUID(), cartId, PaymentMethod.SIMULATED_APPROVE))
			.isInstanceOf(ResponseStatusException.class)
			.hasMessageContaining("cart changed");
		assertThat(jdbc.queryForObject("select count(*) from orders", Integer.class)).isEqualTo(1);
		assertStock(8, 0);
	}

	@Test
	void cartOutageAfterPaymentIsFinishedByTheJob() {
		doThrow(new QueryTimeoutException("redis down")).doCallRealMethod()
			.when(carts)
			.removePurchased(any(), any(), any());
		OrderView order = checkout.checkout(key, cartId, PaymentMethod.SIMULATED_APPROVE);
		assertThat(order.status()).isEqualTo(OrderStatus.PENDING_PAYMENT);
		runJob();
		assertStatus(order, OrderStatus.PAID);
		assertStock(8, 0);
		assertThat(carts.quantities(cartId)).isEmpty();
	}

	@Test
	void crashBetweenCartUpdateAndSettlementDoesNotEmptyTheCartTwice() {
		OrderView order = checkout.checkout(key, cartId, PaymentMethod.SIMULATED_TIMEOUT);
		carts.removePurchased(cartId, order.id(), Map.of(productId, 2)); // then the app crashed
		carts.put(cartId, productId, 2); // and the customer added it again
		runJob();
		assertStatus(order, OrderStatus.PAID);
		assertThat(carts.quantities(cartId)).isEqualTo(Map.of(productId, 2));
	}

	private void runJob() {
		jdbc.update("update orders set created_at = now() - interval '5 minutes'");
		checkout.settlePendingOrders();
	}

	private void assertStatus(OrderView order, OrderStatus expected) {
		assertThat(jdbc.queryForObject("select status from orders where id = ?", String.class, order.id()))
			.isEqualTo(expected.name());
	}

	private void assertStock(int available, int reserved) {
		assertThat(jdbc.queryForMap("select available, reserved from inventory where product_id = ?", productId))
			.containsEntry("available", available)
			.containsEntry("reserved", reserved);
	}

	private long insert(String sku) {
		Long id = jdbc.queryForObject(
				"insert into products (sku, name, price_cents) values (?, ?, 1000) returning id", Long.class, sku, sku);
		jdbc.update("insert into inventory (product_id, available) values (?, 10)", id);
		return id;
	}

}
