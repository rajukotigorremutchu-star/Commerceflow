package com.commerceflow.checkoutservice.payment;

import java.util.UUID;

import org.springframework.stereotype.Component;

/** SIMULATED: moves no money and calls no provider. The payment method alone decides the result. */
@Component
class SimulatedPaymentGateway implements PaymentGateway {

	@Override
	public PaymentResult charge(UUID orderId, long amountCents, PaymentMethod method) {
		return switch (method) {
			case SIMULATED_APPROVE -> PaymentResult.APPROVED;
			case SIMULATED_DECLINE -> PaymentResult.DECLINED;
			case SIMULATED_TIMEOUT -> PaymentResult.UNKNOWN;
		};
	}

}
