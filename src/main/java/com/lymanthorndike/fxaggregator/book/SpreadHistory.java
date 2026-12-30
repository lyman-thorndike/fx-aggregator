package com.lymanthorndike.fxaggregator.book;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.List;
import java.util.function.BiFunction;

import com.lymanthorndike.fxaggregator.pair.CurrencyPair;

final class SpreadHistory {

	record Sample(Instant timestamp, BigDecimal spreadPips) {}

	private static final int WINDOW = 600;
	private final Clock clock;
	private final long started;
	private final BiFunction<CurrencyPair, Instant, TopOfBook> topAt;
	private final EnumMap<CurrencyPair, ArrayDeque<Sample>> windows = new EnumMap<>(CurrencyPair.class);

	SpreadHistory(Clock clock, BiFunction<CurrencyPair, Instant, TopOfBook> topAt) {
		this.clock = clock;
		this.started = clock.instant().getEpochSecond();
		this.topAt = topAt;
		for (CurrencyPair pair : CurrencyPair.values()) {
			windows.put(pair, new ArrayDeque<>(WINDOW));
		}
	}

	List<Sample> samples(CurrencyPair pair) {
		var window = windows.get(pair);
		synchronized (window) {
			advance(pair, window);
			return List.copyOf(window);
		}
	}

	Sample latest(CurrencyPair pair) {
		var window = windows.get(pair);
		synchronized (window) {
			advance(pair, window);
			return window.getLast();
		}
	}

	private void advance(CurrencyPair pair, ArrayDeque<Sample> window) {
		long now = clock.instant().getEpochSecond();
		long first = Math.max(Math.min(started, now), now - WINDOW + 1);
		if (!window.isEmpty() && window.getLast().timestamp().getEpochSecond() > now) {
			window.clear();
		}
		while (!window.isEmpty() && window.getFirst().timestamp().getEpochSecond() < first) {
			window.removeFirst();
		}
		long next = window.isEmpty() ? first : window.getLast().timestamp().getEpochSecond() + 1;
		for (long second = next; second <= now; second++) {
			Instant at = Instant.ofEpochSecond(second);
			window.addLast(new Sample(at, topAt.apply(pair, at).spreadPips().orElse(null)));
		}
	}

}
