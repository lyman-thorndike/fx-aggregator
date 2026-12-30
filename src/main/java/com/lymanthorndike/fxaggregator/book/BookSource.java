package com.lymanthorndike.fxaggregator.book;

import java.time.Duration;
import java.util.Objects;

import com.lymanthorndike.fxaggregator.provider.Ladder;
import com.lymanthorndike.fxaggregator.provider.LiquidityKind;

/**
 * One provider's input to a book: its latest ladder for the pair and what the book needs
 * to know about how the provider trades.
 *
 * @param providerId the provider
 * @param stalenessLimit how old the ladder may be before it leaves the book
 * @param liquidity whether the provider's levels are sweepable or full amount
 * @param ladder the provider's latest ladder for the pair
 */
public record BookSource(String providerId, Duration stalenessLimit, LiquidityKind liquidity, Ladder ladder) {

	public BookSource {
		Objects.requireNonNull(providerId, "providerId");
		Objects.requireNonNull(stalenessLimit, "stalenessLimit");
		Objects.requireNonNull(liquidity, "liquidity");
		Objects.requireNonNull(ladder, "ladder");
		if (!providerId.equals(ladder.providerId())) {
			throw new IllegalArgumentException("ladder is from " + ladder.providerId() + ", not " + providerId);
		}
	}

}
