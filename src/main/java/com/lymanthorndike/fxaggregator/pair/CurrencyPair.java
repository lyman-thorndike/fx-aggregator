package com.lymanthorndike.fxaggregator.pair;

import java.util.Locale;
import java.util.Optional;

/**
 * A spot FX currency pair, written BASE/QUOTE. Prices are quoted to a tenth of a pip:
 * five decimal places for most pairs and three for JPY pairs.
 */
public enum CurrencyPair {

	EUR_USD("EUR", "USD"),
	USD_JPY("USD", "JPY"),
	GBP_USD("GBP", "USD"),
	AUD_USD("AUD", "USD"),
	USD_CHF("USD", "CHF"),
	USD_CAD("USD", "CAD"),
	EUR_GBP("EUR", "GBP"),
	EUR_JPY("EUR", "JPY");

	private final String base;
	private final String quote;

	CurrencyPair(String base, String quote) {
		this.base = base;
		this.quote = quote;
	}

	public String base() {
		return base;
	}

	public String quote() {
		return quote;
	}

	/** The pair as the desk writes it, for example {@code EUR/USD}. */
	public String symbol() {
		return base + "/" + quote;
	}

	/** The pair without a separator, for example {@code EURUSD}, as used in URLs. */
	public String code() {
		return base + quote;
	}

	/** Decimal places a price in this pair is quoted to. */
	public int scale() {
		return "JPY".equals(quote) ? 3 : 5;
	}

	/** A cross is a pair that doesn't include USD. */
	public boolean isCross() {
		return !"USD".equals(base) && !"USD".equals(quote);
	}

	/**
	 * Finds a pair by its code ({@code EURUSD}) or its symbol with any one-character
	 * separator ({@code EUR/USD}, {@code EUR-USD}), ignoring case.
	 */
	public static Optional<CurrencyPair> fromCode(String text) {
		if (text == null) {
			return Optional.empty();
		}
		String normalised = text.trim().toUpperCase(Locale.ROOT);
		if (normalised.length() == 7) {
			normalised = normalised.substring(0, 3) + normalised.substring(4);
		}
		for (CurrencyPair pair : values()) {
			if (pair.code().equals(normalised)) {
				return Optional.of(pair);
			}
		}
		return Optional.empty();
	}

}
