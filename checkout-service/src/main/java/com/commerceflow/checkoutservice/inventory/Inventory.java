package com.commerceflow.checkoutservice.inventory;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "inventory")
public class Inventory {

	@Id
	private Long productId;

	private int available;

	private int reserved;

	protected Inventory() {
	}

}
