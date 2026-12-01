package com.commerceflow.checkoutservice.product;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface ProductRepository extends Repository<Product, Long> {

	String VIEW = """
			select new com.commerceflow.checkoutservice.product.ProductView(
			    p.id, p.sku, p.name, p.description, p.priceCents, i.available)
			from Product p join Inventory i on i.productId = p.id
			where p.active = true
			""";

	@Query(value = VIEW + " order by p.id", countQuery = "select count(p) from Product p join Inventory i on i.productId = p.id where p.active = true")
	Page<ProductView> findActive(Pageable pageable);

	@Query(VIEW + " and p.id = :id")
	Optional<ProductView> findActiveById(Long id);

}
