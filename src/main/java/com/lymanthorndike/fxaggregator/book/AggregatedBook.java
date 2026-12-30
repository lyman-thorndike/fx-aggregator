package com.lymanthorndike.fxaggregator.book;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

import com.lymanthorndike.fxaggregator.pair.CurrencyPair;

/**
 * Every fresh provider's levels for one pair at one instant, merged.
 *
 * @param pair the currency pair
 * @param asOf the instant the book is for
 * @param state whether the raw top of book is normal, locked or crossed
 * @param causedBy the providers that locked or crossed the book, empty when it is normal
 * @param topOfBook the best bid and ask that can be traded: never crossed
 * @param rawTopOfBook the best bid and ask across every fresh provider, which may be
 *        locked or crossed
 * @param bids every fresh provider's bids, highest first
 * @param asks every fresh provider's asks, lowest first
 * @param staleProviders providers whose quotes were older than their staleness limit and
 *        contribute no levels
 */
public record AggregatedBook(CurrencyPair pair, Instant asOf, BookState state, List<String> causedBy,
		TopOfBook topOfBook, TopOfBook rawTopOfBook, List<BookLevel> bids, List<BookLevel> asks,
		List<String> staleProviders) {

	public AggregatedBook {
		Objects.requireNonNull(pair, "pair");
		Objects.requireNonNull(asOf, "asOf");
		Objects.requireNonNull(state, "state");
		Objects.requireNonNull(topOfBook, "topOfBook");
		Objects.requireNonNull(rawTopOfBook, "rawTopOfBook");
		causedBy = List.copyOf(causedBy);
		bids = List.copyOf(bids);
		asks = List.copyOf(asks);
		staleProviders = List.copyOf(staleProviders);
	}

}
