package com.lymanthorndike.fxaggregator.mock;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.lymanthorndike.fxaggregator.pair.CurrencyPair;
import com.lymanthorndike.fxaggregator.provider.Ladder;
import com.lymanthorndike.fxaggregator.provider.LiquidityProvider;
import com.lymanthorndike.fxaggregator.provider.ProviderConfig;
import com.lymanthorndike.fxaggregator.provider.Quote;
import com.lymanthorndike.fxaggregator.provider.ExecutionStyle;
import com.lymanthorndike.fxaggregator.routing.Side;

/**
 * A mock liquidity provider: it quotes ladders around the shared {@link MarketModel} mid
 * with its own spread, skew, update rate and stale periods, all from its
 * {@link Personality}. Nothing is fetched from outside the service.
 *
 * <p>A ladder is computed when asked for. The provider updates a pair at fixed intervals,
 * so the ladder at any instant is the one it computed at its latest update, which also
 * gives a stable quote ID until the next one. Updates that fall in a stale period
 * don't happen, so the ladder stays the one from before the period until the first
 * update after it.
 */
final class MockLiquidityProvider implements LiquidityProvider {

	private static final long SKEW_STREAM = 2;
	private static final long SPREAD_STREAM = 3;
	private static final long STALE_STREAM = 4;
	private static final long MINUTE_MILLIS = 60_000;

	private final Personality personality;
	private final MarketModel market;
	private final DeterministicNoise noise;
	private final Clock clock;
	private final long providerKey;

	MockLiquidityProvider(Personality personality, MarketModel market, long seed, Clock clock) {
		this.personality = personality;
		this.market = market;
		this.noise = new DeterministicNoise(seed);
		this.clock = clock;
		this.providerKey = personality.id().hashCode();
	}

	@Override
	public String id() {
		return personality.id();
	}

	@Override
	public String name() {
		return personality.name();
	}

	@Override
	public ProviderConfig config() {
		return personality.config();
	}

	@Override
	public boolean accepts(CurrencyPair pair, Side side, Instant submittedAt) {
		if (config().execution() == ExecutionStyle.FIRM) {
			return true;
		}
		var before = market.mid(pair, submittedAt);
		var after = market.mid(pair, submittedAt.plus(config().typicalHoldTime()));
		var tolerance = BigDecimal.valueOf(personality.tolerance(), pair.scale() + 1);
		return side.cost(before, after).compareTo(tolerance) <= 0;
	}

	@Override
	public List<CurrencyPair> pairs() {
		return List.of(CurrencyPair.values());
	}

	@Override
	public Optional<Ladder> ladder(CurrencyPair pair) {
		return ladder(pair, clock.instant());
	}

	@Override
	public Optional<Ladder> ladder(CurrencyPair pair, Instant asOf) {
		long updatedAt = lastUpdate(pair, asOf.toEpochMilli());
		return Optional.of(ladderAt(pair, updatedAt));
	}

	/**
	 * When this provider last updated the pair, as of {@code now}: the latest update
	 * instant at or before {@code now} that isn't inside a stale period. Stale periods can
	 * overlap, so stepping back out of one can land in another.
	 */
	long lastUpdate(CurrencyPair pair, long now) {
		long interval = updateInterval(pair);
		long latest = Math.floorDiv(now, interval) * interval;
		long staleSince;
		while ((staleSince = staleSince(pair, latest)) != Long.MAX_VALUE) {
			latest = Math.floorDiv(staleSince - 1, interval) * interval;
		}
		return latest;
	}

	private long updateInterval(CurrencyPair pair) {
		return pair.isCross() ? personality.crossUpdateMillis() : personality.majorUpdateMillis();
	}

	/**
	 * The start of the stale period {@code now} falls in, or {@link Long#MAX_VALUE} if it
	 * isn't in one. Each minute may hold one stale period, starting anywhere in it, so
	 * one from the previous minute can still be running.
	 */
	private long staleSince(CurrencyPair pair, long now) {
		if (personality.staleChancePerMinute() <= 0) {
			return Long.MAX_VALUE;
		}
		long minute = Math.floorDiv(now, MINUTE_MILLIS);
		for (long candidate = minute - 1; candidate <= minute; candidate++) {
			if (noise.uniform(STALE_STREAM, providerKey, pair.ordinal(), candidate, 0) >= personality
				.staleChancePerMinute()) {
				continue;
			}
			long start = candidate * MINUTE_MILLIS
					+ (long) (noise.uniform(STALE_STREAM, providerKey, pair.ordinal(), candidate, 1) * MINUTE_MILLIS);
			long length = personality.minStaleMillis() + (long) (noise.uniform(STALE_STREAM, providerKey,
					pair.ordinal(), candidate, 2) * (personality.maxStaleMillis() - personality.minStaleMillis()));
			if (start <= now && now < start + length) {
				return start;
			}
		}
		return Long.MAX_VALUE;
	}

	/** The ladder this provider computed at an update instant. */
	Ladder ladderAt(CurrencyPair pair, long updatedAt) {
		double multiplier = MarketModel.spreadMultiplier(pair);
		double skewPips = personality.skewPips()
				* noise.smooth(noise.hash(SKEW_STREAM, providerKey, pair.ordinal()), updatedAt, 20_000);
		double mid = market.midPoints(pair, updatedAt) + skewPips * MarketModel.POINTS_PER_PIP;
		double spreadPips = (personality.spreadPips() + personality.spreadVariationPips()
				* noise.smooth(noise.hash(SPREAD_STREAM, providerKey, pair.ordinal()), updatedAt, 30_000))
				* multiplier;
		long spread = Math.max(1, Math.round(spreadPips * MarketModel.POINTS_PER_PIP));
		long step = Math.max(1, Math.round(personality.levelStepPips() * multiplier * MarketModel.POINTS_PER_PIP));
		long topBid = Math.round(mid - spread / 2.0);
		long topAsk = topBid + spread;

		String idStem = personality.quoteIdPrefix() + "-" + pair.code() + "-"
				+ Long.toHexString(updatedAt).toUpperCase(Locale.ROOT) + "-";
		List<Quote> levels = new ArrayList<>();
		for (int level = 0; level < personality.sizes().size(); level++) {
			BigDecimal bid = BigDecimal.valueOf(topBid - level * step, pair.scale());
			BigDecimal ask = BigDecimal.valueOf(topAsk + level * step, pair.scale());
			levels.add(new Quote(idStem + (level + 1), personality.sizes().get(level), bid, ask));
		}
		return new Ladder(personality.id(), pair, Instant.ofEpochMilli(updatedAt), levels);
	}

}
