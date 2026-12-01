package com.commerceflow.checkoutservice.payment;

import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** SIMULATED: moves no money and calls no provider. The payment method alone decides the result. */
@Component
class SimulatedPaymentGateway implements PaymentGateway {

	private final JdbcClient jdbc;

	SimulatedPaymentGateway(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public PaymentResult charge(UUID orderId, long amountCents, PaymentMethod method) {
		boolean approve = method == PaymentMethod.SIMULATED_APPROVE || method == PaymentMethod.SIMULATED_TIMEOUT;
		PaymentResult recorded = record(orderId, amountCents, approve ? "APPROVED" : "DECLINED");
		boolean answerLost = method == PaymentMethod.SIMULATED_TIMEOUT
				|| method == PaymentMethod.SIMULATED_TIMEOUT_DECLINE;
		return answerLost ? PaymentResult.UNKNOWN : recorded;
	}

	@Override
	public PaymentResult resolve(UUID orderId) {
		return record(orderId, 0, "CANCELLED");
	}

	/** The first outcome recorded for an order wins. */
	private PaymentResult record(UUID orderId, long amountCents, String outcome) {
		jdbc.sql("""
				insert into simulated_payments (order_id, amount_cents, outcome) values (:id, :amount, :outcome)
				on conflict (order_id) do nothing
				""").param("id", orderId).param("amount", amountCents).param("outcome", outcome).update();
		String recorded = jdbc.sql("select outcome from simulated_payments where order_id = :id")
			.param("id", orderId)
			.query(String.class)
			.single();
		return recorded.equals("APPROVED") ? PaymentResult.APPROVED : PaymentResult.DECLINED;
	}

}
