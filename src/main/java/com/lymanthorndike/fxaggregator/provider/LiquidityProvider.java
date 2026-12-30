package com.lymanthorndike.fxaggregator.provider;

import java.util.List;
import java.util.Optional;
import java.time.Instant;

import com.lymanthorndike.fxaggregator.pair.CurrencyPair;
import com.lymanthorndike.fxaggregator.routing.Side;

/** A source of executable prices: a bank or non-bank market maker that streams ladders. */
public interface LiquidityProvider {

	/** A stable, URL-safe identifier. */
	String id();

	/** The provider's name, as the desk knows it. */
	String name();

	ProviderConfig config();

	/** The pairs this provider quotes. */
	List<CurrencyPair> pairs();

	/**
	 * The provider's latest ladder for a pair, or empty if it doesn't quote the pair.
	 * The ladder's {@code updatedAt} says how fresh it is; a caller decides whether it
	 * is stale against {@link ProviderConfig#stalenessLimit()}.
	 */
	Optional<Ladder> ladder(CurrencyPair pair);

	Optional<Ladder> ladder(CurrencyPair pair, Instant asOf);

	boolean accepts(CurrencyPair pair, Side side, Instant submittedAt);

}
