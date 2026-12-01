package com.commerceflow.checkoutservice.cart;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

import com.commerceflow.checkoutservice.TestcontainersConfiguration;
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
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional // rolls back Postgres only; each test uses its own cart id in Redis
class CartApiTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	StringRedisTemplate redis;

	UUID cartId;

	long productId;

	@BeforeEach
	void setUp() {
		cartId = UUID.randomUUID();
		productId = insert("CART-A", 1234);
	}

	@Test
	void newCartIsEmpty() throws Exception {
		mvc.perform(get("/api/carts/{id}", cartId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items").isEmpty())
			.andExpect(jsonPath("$.totalCents").value(0));
	}

	@Test
	void addsItemsAndTotalsThem() throws Exception {
		long other = insert("CART-B", 100);
		putItem(productId, 2).andExpect(status().isOk());
		putItem(other, 3).andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(2))
			.andExpect(jsonPath("$.items[0].lineTotalCents").value(2468))
			.andExpect(jsonPath("$.totalCents").value(2768));
	}

	@Test
	void repeatingAPutDoesNotAddMore() throws Exception {
		putItem(productId, 2);
		putItem(productId, 2).andExpect(jsonPath("$.items[0].quantity").value(2));
	}

	@Test
	void usesTheCurrentPrice() throws Exception {
		putItem(productId, 1);
		jdbc.update("update products set price_cents = 999 where id = ?", productId);
		mvc.perform(get("/api/carts/{id}", cartId)).andExpect(jsonPath("$.totalCents").value(999));
	}

	@Test
	void reportsProductsThatBecameUnavailable() throws Exception {
		putItem(productId, 1);
		jdbc.update("update products set active = false where id = ?", productId);
		mvc.perform(get("/api/carts/{id}", cartId))
			.andExpect(jsonPath("$.items").isEmpty())
			.andExpect(jsonPath("$.unavailableProductIds[0]").value(productId));
	}

	@Test
	void removesItems() throws Exception {
		putItem(productId, 1);
		mvc.perform(delete("/api/carts/{id}/items/{productId}", cartId, productId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items").isEmpty());
		assertThat(redis.hasKey("cart:" + cartId)).isFalse();
	}

	@Test
	void everyChangeResetsTheSevenDayExpiry() throws Exception {
		long other = insert("CART-B", 100);
		putItem(productId, 1);
		putItem(other, 1);
		assertSevenDays();
		redis.expire("cart:" + cartId, 60, TimeUnit.SECONDS);
		mvc.perform(delete("/api/carts/{id}/items/{productId}", cartId, other));
		assertSevenDays();
		redis.expire("cart:" + cartId, 60, TimeUnit.SECONDS);
		putItem(productId, 2);
		assertSevenDays();
	}

	@Test
	void rejectsBadInput() throws Exception {
		putItem(productId, 0).andExpect(status().isBadRequest());
		putItem(productId, 100).andExpect(status().isBadRequest());
		putItem(Long.MAX_VALUE, 1).andExpect(status().isNotFound());
		mvc.perform(get("/api/carts/not-a-uuid")).andExpect(status().isBadRequest());
	}

	private void assertSevenDays() {
		assertThat(redis.getExpire("cart:" + cartId)).isBetween(604_700L, 604_800L);
	}

	private ResultActions putItem(long id, int quantity) throws Exception {
		return mvc.perform(put("/api/carts/{id}/items/{productId}", cartId, id)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"quantity\": " + quantity + "}"));
	}

	private long insert(String sku, long priceCents) {
		Long id = jdbc.queryForObject(
				"insert into products (sku, name, price_cents) values (?, ?, ?) returning id", Long.class, sku, sku,
				priceCents);
		jdbc.update("insert into inventory (product_id, available) values (?, 7)", id);
		return id;
	}

}
