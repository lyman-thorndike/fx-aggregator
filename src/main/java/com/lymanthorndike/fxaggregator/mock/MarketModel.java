package com.lymanthorndike.fxaggregator.mock;

import java.math.BigDecimal;
import java.time.Instant;

import com.lymanthorndike.fxaggregator.pair.CurrencyPair;

/**
 * The mock market's shared underlying mid price for each pair. Every mock provider
 * quotes around it, so they agree most of the time.
 *
 * <p>The mid is computed from the time and a fixed seed when asked for: layers of
 * smooth noise from two seconds to two hours, so it wanders like a real price, is the
 * same for the same instant, and is continuous across idle periods and restarts.
 * Crosses are derived from their USD legs, so EUR/JPY stays consistent with EUR/USD and
 * USD/JPY.
 *
 * <p>Prices here are in points, a tenth of a pip, which is the last decimal place a pair
 * is quoted to. Providers round them to whole points and hand out {@link BigDecimal}s.
 */
public final class MarketModel {

	/** Points in a pip, for every pair. */
	static final int POINTS_PER_PIP = 10;

	private static final long[] PERIODS_MILLIS = { 2_000, 20_000, 180_000, 1_200_000, 7_200_000 };

	private static final double[] AMPLITUDES_PIPS = { 0.4, 1.5, 5, 15, 40 };

	private static final long MARKET_STREAM = 1;

	private final DeterministicNoise noise;

	public MarketModel(long seed) {
		this.noise = new DeterministicNoise(seed);
	}

	/** The underlying mid at an instant, to a hundredth of a pip. */
	public BigDecimal mid(CurrencyPair pair, Instant at) {
		double points = midPoints(pair, at.toEpochMilli());
		return BigDecimal.valueOf(Math.round(points * 10), pair.scale() + 1);
	}

	/** The underlying mid at an instant, in points. */
	double midPoints(CurrencyPair pair, long epochMillis) {
		return switch (pair) {
			case EUR_GBP -> toPoints(CurrencyPair.EUR_GBP.scale(),
					price(CurrencyPair.EUR_USD, epochMillis) / price(CurrencyPair.GBP_USD, epochMillis));
			case EUR_JPY -> toPoints(CurrencyPair.EUR_JPY.scale(),
					price(CurrencyPair.EUR_USD, epochMillis) * price(CurrencyPair.USD_JPY, epochMillis));
			default -> legPoints(pair, epochMillis);
		};
	}

	private double legPoints(CurrencyPair pair, long epochMillis) {
		double pips = 0;
		for (int octave = 0; octave < PERIODS_MILLIS.length; octave++) {
			long stream = noise.hash(MARKET_STREAM, pair.ordinal(), octave);
			pips += AMPLITUDES_PIPS[octave] * noise.smooth(stream, epochMillis, PERIODS_MILLIS[octave]);
		}
		return basePoints(pair) + pips * volatility(pair) * POINTS_PER_PIP;
	}

	private double price(CurrencyPair pair, long epochMillis) {
		return legPoints(pair, epochMillis) / Math.pow(10, pair.scale());
	}

	private static double toPoints(int scale, double price) {
		return price * Math.pow(10, scale);
	}

	/** Where each USD pair starts, in points. */
	private static long basePoints(CurrencyPair pair) {
		return switch (pair) {
			case EUR_USD -> 108_450;
			case USD_JPY -> 151_250;
			case GBP_USD -> 126_780;
			case AUD_USD -> 65_840;
			case USD_CHF -> 88_120;
			case USD_CAD -> 136_540;
			case EUR_GBP, EUR_JPY -> throw new IllegalArgumentException(pair + " is derived from its legs");
		};
	}

	/** How much each USD pair moves, relative to EUR/USD. */
	private static double volatility(CurrencyPair pair) {
		return switch (pair) {
			case EUR_USD -> 1.0;
			case USD_JPY -> 1.2;
			case GBP_USD -> 1.25;
			case AUD_USD -> 0.9;
			case USD_CHF -> 0.9;
			case USD_CAD -> 1.0;
			case EUR_GBP, EUR_JPY -> throw new IllegalArgumentException(pair + " is derived from its legs");
		};
	}

	/** How wide spreads in each pair are, relative to EUR/USD. */
	static double spreadMultiplier(CurrencyPair pair) {
		return switch (pair) {
			case EUR_USD -> 1.0;
			case USD_JPY -> 1.1;
			case GBP_USD -> 1.4;
			case AUD_USD -> 1.3;
			case USD_CHF -> 1.5;
			case USD_CAD -> 1.5;
			case EUR_GBP -> 1.6;
			case EUR_JPY -> 2.0;
		};
	}

}
