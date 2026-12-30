package com.lymanthorndike.fxaggregator.book;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

import com.lymanthorndike.fxaggregator.pair.CurrencyPair;

/**
 * The best bid and best ask, and the spread between them in pips. A side is empty when no
 * provider quotes it.
 */
public record TopOfBook(Optional<BookLevel> bid, Optional<BookLevel> ask, Optional<BigDecimal> spreadPips) {

	static TopOfBook of(CurrencyPair pair, Optional<BookLevel> bid, Optional<BookLevel> ask) {
		Optional<BigDecimal> spread = bid.isPresent() && ask.isPresent()
				? Optional.of(pips(pair, ask.get().price().subtract(bid.get().price())))
				: Optional.empty();
		return new TopOfBook(bid, ask, spread);
	}

	/** A price difference in pips, to a tenth of a pip. */
	static BigDecimal pips(CurrencyPair pair, BigDecimal difference) {
		return difference.movePointRight(pair.scale() - 1).setScale(1, RoundingMode.HALF_EVEN);
	}

}
