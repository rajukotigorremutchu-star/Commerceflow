package com.commerceflow.checkoutservice.checkout;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Safe to run on several instances at once: an order can only be settled once. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "commerceflow.pending-orders.enabled", matchIfMissing = true)
class PendingOrderJob {

	private final CheckoutService checkout;

	PendingOrderJob(CheckoutService checkout) {
		this.checkout = checkout;
	}

	@Scheduled(fixedDelayString = "${commerceflow.pending-orders.interval}")
	void run() {
		checkout.settlePendingOrders();
	}

}
