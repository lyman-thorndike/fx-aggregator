package com.lymanthorndike.fxaggregator.provider;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * One level of a provider's ladder: the provider buys up to {@code amount} of the base
 * currency at {@code bid} and sells it at {@code ask}.
 */
public record Quote(String quoteId, BigDecimal amount, BigDecimal bid, BigDecimal ask) {

	public Quote {
		Objects.requireNonNull(quoteId, "quoteId");
		Objects.requireNonNull(amount, "amount");
		Objects.requireNonNull(bid, "bid");
		Objects.requireNonNull(ask, "ask");
		if (amount.signum() <= 0) {
			throw new IllegalArgumentException("amount must be positive");
		}
		if (bid.compareTo(ask) >= 0) {
			throw new IllegalArgumentException("bid must be below ask");
		}
	}

	public BigDecimal spread() {
		return ask.subtract(bid);
	}

}
