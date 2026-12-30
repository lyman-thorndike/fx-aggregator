package com.lymanthorndike.fxaggregator.mock;

import java.math.BigDecimal;
import java.util.List;

import com.lymanthorndike.fxaggregator.provider.ProviderConfig;

/**
 * How a mock provider behaves. Spreads, steps and skew are in pips for EUR/USD; other
 * pairs scale them by {@link MarketModel#spreadMultiplier}.
 *
 * @param id the provider's id
 * @param name the provider's name
 * @param quoteIdPrefix the start of each quote ID
 * @param tolerance hundredths of a pip of adverse movement allowed during last look
 * @param config the configuration the rest of the service sees
 * @param spreadPips the typical top-of-book spread
 * @param spreadVariationPips how far the spread wanders either side of typical
 * @param levelStepPips how much worse each side gets at each deeper level
 * @param skewPips how far the provider's own mid wanders from the shared one
 * @param majorUpdateMillis how often the provider updates a pair with USD in it
 * @param crossUpdateMillis how often it updates a cross
 * @param staleChancePerMinute chance in any minute that a pair stops updating for a while
 * @param minStaleMillis shortest such stale period
 * @param maxStaleMillis longest such stale period, under a minute
 * @param sizes the amount at each level, in the base currency, smallest first
 */
record Personality(
		String id,
		String name,
		String quoteIdPrefix,
		int tolerance,
		ProviderConfig config,
		double spreadPips,
		double spreadVariationPips,
		double levelStepPips,
		double skewPips,
		long majorUpdateMillis,
		long crossUpdateMillis,
		double staleChancePerMinute,
		long minStaleMillis,
		long maxStaleMillis,
		List<BigDecimal> sizes) {

	Personality {
		sizes = List.copyOf(sizes);
		if (sizes.size() < 3) {
			throw new IllegalArgumentException("a ladder needs at least three levels");
		}
		if (maxStaleMillis >= 60_000 || minStaleMillis > maxStaleMillis) {
			throw new IllegalArgumentException("stale periods must be ordered and under a minute");
		}
		if (spreadVariationPips >= spreadPips) {
			throw new IllegalArgumentException("the spread must stay positive");
		}
	}

}
