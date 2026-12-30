package com.lymanthorndike.fxaggregator.book;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

import com.lymanthorndike.fxaggregator.provider.LiquidityKind;

/**
 * One price level on one side of the aggregated book.
 *
 * @param providerId the provider that quoted it
 * @param quoteId the provider's quote ID for the level
 * @param price the bid or ask, at the pair's scale
 * @param amount the size, in the base currency
 * @param liquidity whether it can be swept or only filled in full by this provider
 * @param updatedAt when the provider quoted it
 * @param tradeable false when the provider is held out of the tradeable book because its
 *        prices crossed the book
 */
public record BookLevel(String providerId, String quoteId, BigDecimal price, BigDecimal amount,
		LiquidityKind liquidity, Instant updatedAt, boolean tradeable) {

	public BookLevel {
		Objects.requireNonNull(providerId, "providerId");
		Objects.requireNonNull(quoteId, "quoteId");
		Objects.requireNonNull(price, "price");
		Objects.requireNonNull(amount, "amount");
		Objects.requireNonNull(liquidity, "liquidity");
		Objects.requireNonNull(updatedAt, "updatedAt");
	}

	BookLevel withTradeable(boolean value) {
		return value == tradeable ? this
				: new BookLevel(providerId, quoteId, price, amount, liquidity, updatedAt, value);
	}

}
