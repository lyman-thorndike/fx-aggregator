package com.lymanthorndike.fxaggregator.provider;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import com.lymanthorndike.fxaggregator.pair.CurrencyPair;

/**
 * A provider's current prices for one pair, best level first. Each later level is for
 * a larger amount at the same or a worse price.
 *
 * @param providerId the provider that quoted it
 * @param pair the currency pair
 * @param updatedAt when the provider last updated these prices
 * @param levels the levels, best first
 */
public record Ladder(String providerId, CurrencyPair pair, Instant updatedAt, List<Quote> levels) {

	public Ladder {
		Objects.requireNonNull(providerId, "providerId");
		Objects.requireNonNull(pair, "pair");
		Objects.requireNonNull(updatedAt, "updatedAt");
		levels = List.copyOf(levels);
		if (levels.isEmpty()) {
			throw new IllegalArgumentException("a ladder needs at least one level");
		}
	}

	/** The best level. */
	public Quote top() {
		return levels.get(0);
	}

}
