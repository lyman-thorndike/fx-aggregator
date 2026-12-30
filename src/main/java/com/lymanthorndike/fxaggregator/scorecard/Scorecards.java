package com.lymanthorndike.fxaggregator.scorecard;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.TreeMap;
import java.util.function.BiFunction;

import com.lymanthorndike.fxaggregator.book.AggregatedBook;
import com.lymanthorndike.fxaggregator.pair.CurrencyPair;
import com.lymanthorndike.fxaggregator.routing.Order;
import com.lymanthorndike.fxaggregator.routing.Side;

public final class Scorecards {
	public record Metrics(long attempts, long fills, BigDecimal fillPercent, BigDecimal rejectPercent,
			BigDecimal averageHoldMillis, Long p95HoldMillis, BigDecimal slippagePips, BigDecimal markout1sPips,
			BigDecimal markout5sPips, BigDecimal markout30sPips, BigDecimal topOfBookPercent) {}

	public record Card(String provider, Metrics overall, Map<String, Metrics> pairs, String markoutConvention) {}

	private static final int[] HORIZONS = { 1, 5, 30 };
	private final Map<String, ProviderStats> providers = new LinkedHashMap<>();
	private final PriorityQueue<Mark> pending = new PriorityQueue<>(Comparator.comparing(Mark::due));
	private final Clock clock;
	private final BiFunction<CurrencyPair, Instant, AggregatedBook> books;
	private static final int MAX_SAMPLES = 128;
	private final Instant started;
	private long spacingMillis = 100;
	private int sampled;

	public Scorecards(List<String> ids, Clock clock, BiFunction<CurrencyPair, Instant, AggregatedBook> books) {
		ids.forEach(id -> providers.put(id, new ProviderStats()));
		this.clock = clock;
		this.books = books;
		started = clock.instant();
	}

	public synchronized void record(Order order) {
		var pair = CurrencyPair.fromCode(order.pair()).orElseThrow();
		for (var attempt : order.attempts()) {
			var provider = providers.get(attempt.provider());
			var local = provider.pairs.get(pair);
			provider.overall.record(attempt, pair);
			local.record(attempt, pair);
			if (attempt.fillPrice() != null) {
				var start = mid(pair, attempt.decidedAt());
				if (start == null) continue;
				for (int index = 0; index < HORIZONS.length; index++) {
					pending.add(new Mark(attempt.decidedAt().plusSeconds(HORIZONS[index]), pair, order.side(),
							start, provider.overall.markouts[index], local.markouts[index]));
				}
			}
		}
		advance();
	}

	public synchronized List<Card> snapshot() {
		advance();
		return providers.entrySet().stream().map(entry -> entry.getValue().card(entry.getKey())).toList();
	}

	private record Mark(Instant due, CurrencyPair pair, Side side, BigDecimal start, Mean overall, Mean local) {}

	private BigDecimal mid(CurrencyPair pair, Instant at) {
		var top = books.apply(pair, at).topOfBook();
		if (top.bid().isEmpty() || top.ask().isEmpty()) return null;
		return top.bid().get().price().add(top.ask().get().price()).divide(BigDecimal.TWO);
	}

	private void advance() {
		var now = clock.instant();
		while (!pending.isEmpty() && !pending.peek().due().isAfter(now)) {
			var mark = pending.remove();
			var end = mid(mark.pair(), mark.due());
			if (end == null) continue;
			var pips = mark.side().cost(mark.start(), end).movePointRight(mark.pair().scale() - 1);
			mark.overall().add(pips);
			mark.local().add(pips);
		}
		long elapsed = Duration.between(started, now).toMillis();
		if (elapsed / spacingMillis >= MAX_SAMPLES) {
			do {
				spacingMillis *= 2;
			} while (elapsed / spacingMillis >= MAX_SAMPLES);
			sampled = 0;
			for (var provider : providers.values()) {
				provider.overall.resetShare();
				provider.pairs.values().forEach(Stats::resetShare);
			}
		}
		while (sampled * spacingMillis <= elapsed) {
			sampleLeaders(started.plusMillis(sampled * spacingMillis));
			sampled++;
		}
	}

	private void sampleLeaders(Instant at) {
		for (var pair : CurrencyPair.values()) {
			var book = books.apply(pair, at);
			var top = book.topOfBook();
			if (top.bid().isEmpty() && top.ask().isEmpty()) continue;
			var leaders = new HashSet<String>();
			top.bid().ifPresent(best -> book.bids().stream().filter(level -> level.tradeable()
					&& level.price().compareTo(best.price()) == 0).forEach(level -> leaders.add(level.providerId())));
			top.ask().ifPresent(best -> book.asks().stream().filter(level -> level.tradeable()
					&& level.price().compareTo(best.price()) == 0).forEach(level -> leaders.add(level.providerId())));
			providers.forEach((id, provider) -> {
				provider.overall.sample(leaders.contains(id));
				provider.pairs.get(pair).sample(leaders.contains(id));
			});
		}
	}

	private static final class ProviderStats {
		final Stats overall = new Stats();
		final Map<CurrencyPair, Stats> pairs = new EnumMap<>(CurrencyPair.class);

		ProviderStats() {
			for (var pair : CurrencyPair.values()) pairs.put(pair, new Stats());
		}

		Card card(String id) {
			var rows = new LinkedHashMap<String, Metrics>();
			pairs.forEach((pair, stats) -> rows.put(pair.symbol(), stats.metrics()));
			return new Card(id, overall.metrics(), rows,
					"Mid change since fill in pips: rising favours buys, falling favours sells. Negative is adverse to the desk.");
		}
	}

	private static final class Stats {
		final TreeMap<Long, Long> holds = new TreeMap<>();
		final Mean hold = new Mean();
		final Mean slippage = new Mean();
		final Mean[] markouts = { new Mean(), new Mean(), new Mean() };
		long samples;
		long atTop;
		long rejects;

		void resetShare() {
			samples = 0;
			atTop = 0;
		}

		void sample(boolean leader) {
			samples++;
			if (leader) atTop++;
		}

		void record(Order.Attempt attempt, CurrencyPair pair) {
			holds.merge(attempt.holdMillis(), 1L, Long::sum);
			hold.add(BigDecimal.valueOf(attempt.holdMillis()));
			if (!attempt.accepted()) rejects++;
			if (attempt.fillPrice() != null) slippage.add(attempt.slippage().movePointRight(pair.scale() - 1));
		}

		Long p95() {
			long rank = hold.count - hold.count / 20;
			for (var entry : holds.entrySet()) {
				rank -= entry.getValue();
				if (rank <= 0) return entry.getKey();
			}
			return null;
		}

		Metrics metrics() {
			long attempts = hold.count;
			long fills = slippage.count;
			return new Metrics(attempts, fills, percent(fills, attempts), percent(rejects, attempts),
					hold.value(), p95(), slippage.value(), markouts[0].value(), markouts[1].value(), markouts[2].value(),
					percent(atTop, samples));
		}
	}

	private static BigDecimal percent(long numerator, long denominator) {
		return denominator == 0 ? null : BigDecimal.valueOf(numerator).movePointRight(2)
				.divide(BigDecimal.valueOf(denominator), 1, RoundingMode.HALF_UP);
	}

	private static final class Mean {
		BigDecimal sum = BigDecimal.ZERO;
		long count;

		void add(BigDecimal value) {
			sum = sum.add(value);
			count++;
		}

		BigDecimal value() {
			return count == 0 ? null : sum.divide(BigDecimal.valueOf(count), 1, RoundingMode.HALF_UP);
		}
	}
}
