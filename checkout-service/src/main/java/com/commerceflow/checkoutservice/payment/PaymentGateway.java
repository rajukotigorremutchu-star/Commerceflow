package com.commerceflow.checkoutservice.payment;

import java.util.UUID;

/** The seam where a real payment provider would plug in. */
public interface PaymentGateway {

	PaymentResult charge(UUID orderId, long amountCents, PaymentMethod method);

}
