package com.lymanthorndike.fxaggregator.routing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.lymanthorndike.fxaggregator.client.Client;

public record Order(String id, Instant submittedAt, String pair, Side side, BigDecimal amount, Client client,
		Status status, BigDecimal filledAmount, BigDecimal vwap, List<Attempt> attempts, boolean routingLimitReached) {

	public enum Status { FILLED, PARTIALLY_FILLED, REJECTED }

	public record Attempt(String provider, String quoteId, BigDecimal amount, BigDecimal shownPrice,
			long holdMillis, boolean accepted, BigDecimal fillPrice, BigDecimal originalPrice, BigDecimal slippage) {}
}
