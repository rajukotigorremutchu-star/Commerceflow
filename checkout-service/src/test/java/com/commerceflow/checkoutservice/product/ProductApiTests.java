package com.commerceflow.checkoutservice.product;

import com.commerceflow.checkoutservice.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@Transactional
class ProductApiTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	JdbcTemplate jdbc;

	long activeId;

	long inactiveId;

	@BeforeEach
	void resetProducts() {
		jdbc.update("delete from inventory");
		jdbc.update("delete from products");
		activeId = insert("ACTIVE", true);
		inactiveId = insert("INACTIVE", false);
	}

	@Test
	void listsOnlyActiveProductsWithStock() throws Exception {
		mvc.perform(get("/api/products"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(1))
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].sku").value("ACTIVE"))
			.andExpect(jsonPath("$.items[0].priceCents").value(1234))
			.andExpect(jsonPath("$.items[0].available").value(7));
	}

	@Test
	void pagesThroughProducts() throws Exception {
		long second = insert("SECOND", true);
		mvc.perform(get("/api/products?page=1&size=1"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.totalItems").value(2))
			.andExpect(jsonPath("$.items[0].id").value(second));
	}

	@Test
	void returnsOneProduct() throws Exception {
		mvc.perform(get("/api/products/{id}", activeId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.sku").value("ACTIVE"));
	}

	@Test
	void hidesInactiveAndUnknownProducts() throws Exception {
		mvc.perform(get("/api/products/{id}", inactiveId)).andExpect(status().isNotFound());
		mvc.perform(get("/api/products/{id}", Long.MAX_VALUE))
			.andExpect(status().isNotFound())
			.andExpect(content().contentTypeCompatibleWith("application/problem+json"));
	}

	@Test
	void rejectsBadPaging() throws Exception {
		mvc.perform(get("/api/products?size=101")).andExpect(status().isBadRequest());
		mvc.perform(get("/api/products?page=-1")).andExpect(status().isBadRequest());
	}

	private long insert(String sku, boolean active) {
		Long id = jdbc.queryForObject(
				"insert into products (sku, name, price_cents, active) values (?, ?, 1234, ?) returning id", Long.class,
				sku, sku, active);
		jdbc.update("insert into inventory (product_id, available) values (?, 7)", id);
		return id;
	}

}
