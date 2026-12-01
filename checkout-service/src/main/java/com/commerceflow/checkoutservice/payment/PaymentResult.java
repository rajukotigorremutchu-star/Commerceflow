package com.commerceflow.checkoutservice.payment;

public enum PaymentResult {

	APPROVED, DECLINED,

	/** No answer, so the customer may or may not have been charged. */
	UNKNOWN

}
