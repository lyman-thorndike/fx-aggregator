package com.lymanthorndike.fxaggregator.book;

import static com.lymanthorndike.fxaggregator.pair.CurrencyPair.EUR_USD;
import static com.lymanthorndike.fxaggregator.pair.CurrencyPair.USD_JPY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.lymanthorndike.fxaggregator.provider.LiquidityKind;

class SpreadHistoryTest {

	private static final Instant START = Instant.parse("2026-10-12T10:00:00Z");
	private final Clock clock = mock(Clock.class);

	@Test
	void samplesOncePerSecondAndPreservesMissingSidesBetweenPrices() {
		when(clock.instant()).thenReturn(START);
		var history = new SpreadHistory(clock, (pair, at) -> TopOfBook.of(pair,
				Optional.of(level("1.08430", at)),
				at.equals(START.plusSeconds(1)) ? Optional.empty() : Optional.of(level("1.08437", at))));
		assertEquals(new BigDecimal("0.7"), history.latest(EUR_USD).spreadPips());
		when(clock.instant()).thenReturn(START.plusMillis(999));
		assertEquals(1, history.samples(EUR_USD).size());
		when(clock.instant()).thenReturn(START.plusSeconds(2));
		var samples = history.samples(EUR_USD);
		assertEquals(3, samples.size());
		assertEquals(START.plusSeconds(1), samples.get(1).timestamp());
		assertNull(samples.get(1).spreadPips());
		assertEquals(new BigDecimal("0.7"), samples.getLast().spreadPips());
	}

	@Test
	void rebuildsTheWindowWhenTheClockMovesBackAfterEviction() {
		when(clock.instant()).thenReturn(START);
		var history = new SpreadHistory(clock, (pair, at) -> TopOfBook.of(pair, Optional.empty(), Optional.empty()));
		when(clock.instant()).thenReturn(START.plusSeconds(900));
		history.latest(EUR_USD);
		when(clock.instant()).thenReturn(START.plusSeconds(870));
		assertEquals(START.plusSeconds(870), history.latest(EUR_USD).timestamp());
		var samples = history.samples(EUR_USD);
		assertEquals(600, samples.size());
		assertEquals(START.plusSeconds(271), samples.getFirst().timestamp());
	}

	@Test
	void keepsTheLastSixHundredSecondsPerPairEvenAfterIdleTime() {
		when(clock.instant()).thenReturn(START);
		var history = new SpreadHistory(clock, (pair, at) -> pair == USD_JPY
				? TopOfBook.of(pair, Optional.of(level("154.123", at)), Optional.of(level("154.135", at)))
				: TopOfBook.of(pair, Optional.empty(), Optional.empty()));
		assertEquals(START, history.latest(USD_JPY).timestamp());
		when(clock.instant()).thenReturn(START.plusSeconds(3600));
		assertEquals(600, history.samples(USD_JPY).size());
		when(clock.instant()).thenReturn(START.plusSeconds(3601));
		var samples = history.samples(USD_JPY);
		assertEquals(600, samples.size());
		for (int index = 0; index < samples.size(); index++) {
			assertEquals(START.plusSeconds(3002 + index), samples.get(index).timestamp());
			assertEquals(new BigDecimal("1.2"), samples.get(index).spreadPips());
		}
		assertNull(history.latest(EUR_USD).spreadPips());
	}

	private static BookLevel level(String price, Instant at) {
		return new BookLevel("northgate", "Q-123", new BigDecimal(price), BigDecimal.ONE,
				LiquidityKind.SWEEPABLE, at, true);
	}

}
