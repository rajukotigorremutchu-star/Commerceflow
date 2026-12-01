package com.commerceflow.checkoutservice.checkout;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.commerceflow.checkoutservice.TestcontainersConfiguration;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Not @Transactional: checkout commits its own transactions and the races need real commits.
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class CheckoutApiTests {

	static final String APPROVE = "SIMULATED_APPROVE";

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	StringRedisTemplate redis;

	long productId;

	UUID cartId;

	UUID key;

	@BeforeEach
	void setUp() {
		productId = insert("CHECKOUT-A", 5);
		cartId = UUID.randomUUID();
		key = UUID.randomUUID();
	}

	@AfterEach
	void cleanUp() {
		jdbc.update("delete from simulated_payments");
		jdbc.update("delete from order_events");
		jdbc.update("delete from order_items");
		jdbc.update("delete from orders");
		jdbc.update("delete from inventory where product_id in (select id from products where sku like 'CHECKOUT-%')");
		jdbc.update("delete from products where sku like 'CHECKOUT-%'");
	}

	@Test
	void approvedPaymentSellsStockClearsCartAndCanBeTracked() throws Exception {
		putItem(cartId, productId, 2);
		String body = checkout(key, cartId, APPROVE).andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("PAID"))
			.andExpect(jsonPath("$.totalCents").value(2000))
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertStock(productId, 3, 0);
		assertThat(redis.hasKey("cart:" + cartId)).isFalse();
		jdbc.update("update products set name = 'renamed', price_cents = 1 where id = ?", productId);
		mvc.perform(get("/api/orders/{id}", JsonPath.<String>read(body, "$.id")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].name").value("CHECKOUT-A"))
			.andExpect(jsonPath("$.items[0].unitPriceCents").value(1000))
			.andExpect(jsonPath("$.events[0].status").value("PENDING_PAYMENT"))
			.andExpect(jsonPath("$.events[1].status").value("PAID"));
	}

	@Test
	void declinedPaymentReleasesStockAndKeepsCart() throws Exception {
		putItem(cartId, productId, 2);
		checkout(key, cartId, "SIMULATED_DECLINE").andExpect(status().isPaymentRequired())
			.andExpect(jsonPath("$.status").value("PAYMENT_FAILED"));
		assertStock(productId, 5, 0);
		assertThat(redis.hasKey("cart:" + cartId)).isTrue();
	}

	@Test
	void unknownPaymentKeepsOrderPendingAndStockReserved() throws Exception {
		putItem(cartId, productId, 2);
		checkout(key, cartId, "SIMULATED_TIMEOUT").andExpect(status().isAccepted())
			.andExpect(jsonPath("$.status").value("PENDING_PAYMENT"));
		assertStock(productId, 3, 2);
	}

	@Test
	void shortStockOnOneItemRollsBackEverythingAndTheKeyCanBeRetried() throws Exception {
		long scarce = insert("CHECKOUT-B", 1);
		putItem(cartId, productId, 2);
		putItem(cartId, scarce, 2);
		checkout(key, cartId, APPROVE).andExpect(status().isConflict());
		assertStock(productId, 5, 0);
		assertStock(scarce, 1, 0);
		assertThat(orderCount()).isZero();
		putItem(cartId, scarce, 1);
		checkout(key, cartId, APPROVE).andExpect(status().isCreated());
	}

	@Test
	void repeatingACheckoutReturnsTheSameOrder() throws Exception {
		putItem(cartId, productId, 2);
		String first = checkout(key, cartId, APPROVE).andReturn().getResponse().getContentAsString();
		String second = checkout(key, cartId, APPROVE).andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat(second).isEqualTo(first);
		assertStock(productId, 3, 0);
	}

	@Test
	void reusingAKeyForADifferentRequestIsRejected() throws Exception {
		putItem(cartId, productId, 1);
		checkout(key, cartId, APPROVE);
		checkout(key, UUID.randomUUID(), APPROVE).andExpect(status().is(422));
		checkout(key, cartId, "SIMULATED_DECLINE").andExpect(status().is(422));
	}

	@Test
	void rejectsBadRequests() throws Exception {
		checkout(key, cartId, APPROVE).andExpect(status().isConflict()); // empty cart
		checkout(key, cartId, "REAL_CARD").andExpect(status().isBadRequest());
		mvc.perform(post("/api/checkout").contentType(MediaType.APPLICATION_JSON).content(body(cartId, APPROVE)))
			.andExpect(status().isBadRequest()); // no key
		mvc.perform(get("/api/orders/{id}", UUID.randomUUID())).andExpect(status().isNotFound());
	}

	@Test
	void concurrentBuyersNeverOversell() throws Exception {
		List<Callable<Integer>> buyers = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			UUID cart = UUID.randomUUID();
			putItem(cart, productId, 1);
			buyers.add(() -> checkout(UUID.randomUUID(), cart, APPROVE).andReturn().getResponse().getStatus());
		}
		List<Integer> results = runTogether(buyers);
		assertThat(results).filteredOn((s) -> s == 201).hasSize(5);
		assertThat(results).filteredOn((s) -> s == 409).hasSize(15);
		assertStock(productId, 0, 0);
	}

	@Test
	void concurrentDuplicatesCreateOneOrder() throws Exception {
		putItem(cartId, productId, 1);
		List<Callable<Integer>> clicks = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			clicks.add(() -> checkout(key, cartId, APPROVE).andReturn().getResponse().getStatus());
		}
		// A duplicate that arrives before payment finishes sees the pending order (202).
		assertThat(runTogether(clicks)).allMatch((s) -> s == 201 || s == 202);
		assertThat(orderCount()).isEqualTo(1);
		assertStock(productId, 4, 0);
	}

	@Test
	void differentKeysForOneCartCreateOneOrder() throws Exception {
		putItem(cartId, productId, 1);
		List<Callable<Integer>> clicks = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			clicks.add(() -> checkout(UUID.randomUUID(), cartId, APPROVE).andReturn().getResponse().getStatus());
		}
		List<Integer> results = runTogether(clicks);
		assertThat(results).filteredOn((s) -> s == 201).hasSize(1);
		assertThat(results).filteredOn((s) -> s == 409).hasSize(9);
		assertThat(orderCount()).isEqualTo(1);
		assertStock(productId, 4, 0);
	}

	@Test
	void cartsAddedInOppositeOrderDoNotDeadlock() throws Exception {
		long other = insert("CHECKOUT-B", 5);
		List<Callable<Integer>> buyers = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			UUID cart = UUID.randomUUID();
			putItem(cart, i % 2 == 0 ? productId : other, 1);
			putItem(cart, i % 2 == 0 ? other : productId, 1);
			buyers.add(() -> checkout(UUID.randomUUID(), cart, APPROVE).andReturn().getResponse().getStatus());
		}
		assertThat(runTogether(buyers)).filteredOn((s) -> s == 201).hasSize(5);
		assertStock(productId, 0, 0);
		assertStock(other, 0, 0);
	}

	private List<Integer> runTogether(List<Callable<Integer>> tasks) throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		try (ExecutorService pool = Executors.newFixedThreadPool(tasks.size())) {
			List<Future<Integer>> futures = new ArrayList<>();
			for (Callable<Integer> task : tasks) {
				futures.add(pool.submit(() -> {
					start.await();
					return task.call();
				}));
			}
			start.countDown();
			List<Integer> results = new ArrayList<>();
			for (Future<Integer> future : futures) {
				results.add(future.get());
			}
			return results;
		}
	}

	private ResultActions checkout(UUID key, UUID cartId, String method) throws Exception {
		return mvc.perform(post("/api/checkout").header("Idempotency-Key", key)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body(cartId, method)));
	}

	private static String body(UUID cartId, String method) {
		return "{\"cartId\": \"%s\", \"paymentMethod\": \"%s\"}".formatted(cartId, method);
	}

	private void putItem(UUID cartId, long id, int quantity) throws Exception {
		mvc.perform(put("/api/carts/{id}/items/{productId}", cartId, id).contentType(MediaType.APPLICATION_JSON)
			.content("{\"quantity\": " + quantity + "}")).andExpect(status().isOk());
	}

	private void assertStock(long id, int available, int reserved) {
		assertThat(jdbc.queryForMap("select available, reserved from inventory where product_id = ?", id))
			.containsEntry("available", available)
			.containsEntry("reserved", reserved);
	}

	private int orderCount() {
		return jdbc.queryForObject("select count(*) from orders", Integer.class);
	}

	private long insert(String sku, int available) {
		Long id = jdbc.queryForObject(
				"insert into products (sku, name, price_cents) values (?, ?, 1000) returning id", Long.class, sku, sku);
		jdbc.update("insert into inventory (product_id, available) values (?, ?)", id, available);
		return id;
	}

}
