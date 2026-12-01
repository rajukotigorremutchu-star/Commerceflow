package com.commerceflow.checkoutservice.payment;

import java.util.UUID;

/** The seam where a real payment provider would plug in. */
public interface PaymentGateway {

	/** Charges an order at most once, however often it is called. */
	PaymentResult charge(UUID orderId, long amountCents, PaymentMethod method);

	/**
	 * Finds out what happened to an earlier charge. If the charge never arrived it is cancelled, so
	 * a late one can no longer succeed.
	 */
	PaymentResult resolve(UUID orderId);

}
