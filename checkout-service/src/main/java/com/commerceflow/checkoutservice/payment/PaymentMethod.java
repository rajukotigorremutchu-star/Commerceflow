package com.commerceflow.checkoutservice.payment;

/** Test-only methods. No real card data is ever accepted. */
public enum PaymentMethod {

	SIMULATED_APPROVE, SIMULATED_DECLINE,

	/** The customer is charged but the answer is lost. */
	SIMULATED_TIMEOUT,

	/** The charge is declined but the answer is lost. */
	SIMULATED_TIMEOUT_DECLINE

}
