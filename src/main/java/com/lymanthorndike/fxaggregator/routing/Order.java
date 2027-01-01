package com.lymanthorndike.fxaggregator.routing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.lymanthorndike.fxaggregator.client.Client;

public record Order(String id, Instant submittedAt, String pair, Side side, BigDecimal amount, Client client,
		Status status, BigDecimal filledAmount, BigDecimal vwap, List<Attempt> attempts, boolean routingLimitReached,
		BigDecimal limitPrice, TimeInForce timeInForce, BigDecimal cancelledAmount, Reason unfilledReason) {

	Order(String id, Instant submittedAt, String pair, Side side, BigDecimal amount, Client client,
			Status status, BigDecimal filledAmount, BigDecimal vwap, List<Attempt> attempts, boolean routingLimitReached) {
		this(id, submittedAt, pair, side, amount, client, status, filledAmount, vwap, attempts, routingLimitReached,
				null, null, BigDecimal.ZERO, null);
	}

	public enum Status { FILLED, PARTIALLY_FILLED, REJECTED, CANCELLED }
	public enum TimeInForce { IOC, FOK }
	public enum Reason { INSUFFICIENT_LIQUIDITY, LAST_LOOK_REJECT, ROUTING_LIMIT }

	public record Attempt(String provider, String quoteId, BigDecimal amount, BigDecimal shownPrice,
			long holdMillis, boolean accepted, BigDecimal fillPrice, BigDecimal originalPrice, BigDecimal slippage,
			Instant decidedAt) {}
}
