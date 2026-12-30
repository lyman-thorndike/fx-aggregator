package com.lymanthorndike.fxaggregator.scorecard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.lymanthorndike.fxaggregator.book.AggregatedBook;
import com.lymanthorndike.fxaggregator.book.BookBuilder;
import com.lymanthorndike.fxaggregator.book.BookSource;
import com.lymanthorndike.fxaggregator.pair.CurrencyPair;
import com.lymanthorndike.fxaggregator.provider.Ladder;
import com.lymanthorndike.fxaggregator.provider.LiquidityKind;
import com.lymanthorndike.fxaggregator.provider.Quote;
import com.lymanthorndike.fxaggregator.routing.Order;
import com.lymanthorndike.fxaggregator.routing.Side;

class ScorecardsTest {
	private static final Instant FILL = Instant.parse("2026-03-10T13:00:01Z");
	private final Clock clock = mock(Clock.class);
	private final Scorecards scores;

	ScorecardsTest() {
		when(clock.instant()).thenReturn(FILL);
		scores = new Scorecards(List.of("first", "second"), clock, this::book);
	}

	private AggregatedBook book(CurrencyPair pair, Instant at) {
		var tick = BigDecimal.ONE.movePointLeft(pair.scale());
		var mid = BigDecimal.ONE.add(tick.multiply(BigDecimal.valueOf(Duration.between(FILL, at).toSeconds())));
		var first = source("first", pair, at, mid, tick);
		var second = source("second", pair, at, mid, at.equals(FILL) ? tick : tick.multiply(BigDecimal.TWO));
		return BookBuilder.build(pair, at, List.of(first, second));
	}

	private BookSource source(String id, CurrencyPair pair, Instant at, BigDecimal mid, BigDecimal halfSpread) {
		var quote = new Quote(id, BigDecimal.ONE, mid.subtract(halfSpread), mid.add(halfSpread));
		return new BookSource(id, Duration.ofSeconds(1), LiquidityKind.SWEEPABLE, new Ladder(id, pair, at, List.of(quote)));
	}

	private Order order(String pair, Side side, long hold, String cost) {
		boolean filled = cost != null;
		var slippage = filled ? new BigDecimal(cost) : null;
		var original = BigDecimal.ONE;
		var price = !filled ? null : side == Side.BUY ? original.add(slippage) : original.subtract(slippage);
		var attempt = new Order.Attempt("first", "quote", BigDecimal.ONE, filled ? price : original, hold, filled,
				price, original, slippage, FILL);
		return new Order("FXA-ORD-000001", FILL.minusMillis(hold), pair, side, BigDecimal.ONE, null,
				filled ? Order.Status.FILLED : Order.Status.REJECTED, filled ? BigDecimal.ONE : BigDecimal.ZERO,
				price, List.of(attempt), false, null, null, BigDecimal.ZERO, null);
	}

	@Test
	void countsAttemptsAndWeightsOverallFiguresByObservationsNotPairs() {
		when(clock.instant()).thenReturn(FILL);
		for (int hold = 1; hold <= 18; hold++) scores.record(order("EUR/USD", Side.BUY, hold, null));
		scores.record(order("EUR/USD", Side.BUY, 19, "0.00005"));
		scores.record(order("USD/JPY", Side.SELL, 20, "-0.001"));
		var card = scores.snapshot().getFirst();
		var total = card.overall();
		assertEquals(20, total.attempts());
		assertEquals(2, total.fills());
		assertEquals(new BigDecimal("10.0"), total.fillPercent());
		assertEquals(new BigDecimal("90.0"), total.rejectPercent());
		assertEquals(new BigDecimal("10.5"), total.averageHoldMillis());
		assertEquals(19L, total.p95HoldMillis());
		assertEquals(new BigDecimal("0.2"), total.slippagePips());
		assertEquals(new BigDecimal("5.3"), card.pairs().get("EUR/USD").fillPercent());
		assertEquals(new BigDecimal("-0.1"), card.pairs().get("USD/JPY").slippagePips());
	}

	@Test
	void usesExactHorizonMidsEvenAfterIdleAndSignsEachSideForTheDesk() {
		when(clock.instant()).thenReturn(FILL);
		scores.record(order("EUR/USD", Side.BUY, 80, "0"));
		scores.record(order("USD/JPY", Side.SELL, 30, "0"));
		assertNull(scores.snapshot().getFirst().overall().markout1sPips());
		when(clock.instant()).thenReturn(FILL.plusSeconds(1));
		var early = scores.snapshot().getFirst().pairs().get("EUR/USD");
		assertEquals(new BigDecimal("0.1"), early.markout1sPips());
		assertNull(early.markout5sPips());
		when(clock.instant()).thenReturn(FILL.plusSeconds(61));
		var card = scores.snapshot().getFirst();
		assertEquals(new BigDecimal("0.5"), card.pairs().get("EUR/USD").markout5sPips());
		assertEquals(new BigDecimal("-3.0"), card.pairs().get("USD/JPY").markout30sPips());
		assertEquals(new BigDecimal("0.0"), card.overall().markout30sPips());
	}

	@Test
	void samplesTheSameHistoryAcrossIdleGapsAndIrregularRequests() {
		var idle = new Scorecards(List.of("first", "second"), clock, this::book);
		when(clock.instant()).thenReturn(FILL.plusMillis(155));
		scores.snapshot();
		when(clock.instant()).thenReturn(FILL.plusMillis(399));
		scores.record(order("EUR/USD", Side.BUY, 10, null));
		when(clock.instant()).thenReturn(FILL.plusMillis(910));
		var busy = scores.snapshot().getLast();
		assertEquals(new BigDecimal("10.0"), busy.overall().topOfBookPercent());
		assertEquals(busy, idle.snapshot().getLast());
	}

	@Test
	void boundsReplayAfterADayWithoutDependingOnRequestHistory() {
		var builds = new AtomicInteger();
		var idle = new Scorecards(List.of("first", "second"), clock, (pair, at) -> {
			assertTrue(builds.incrementAndGet() <= 128 * CurrencyPair.values().length);
			return book(pair, at);
		});
		when(clock.instant()).thenReturn(FILL.plusSeconds(20));
		scores.snapshot();
		when(clock.instant()).thenReturn(FILL.plus(Duration.ofDays(1)));
		var rejected = order("EUR/USD", Side.BUY, 10, null);
		idle.record(rejected);
		scores.record(rejected);
		var cards = idle.snapshot();
		assertEquals(scores.snapshot(), cards);
		assertEquals(1, cards.getFirst().overall().attempts());
		assertEquals(new BigDecimal("0.9"), cards.getLast().overall().topOfBookPercent());
	}

	@Test
	void countsTiedLeadersJustOnceAndShowsNoOrderMetricsForAnIdleProvider() {
		when(clock.instant()).thenReturn(FILL);
		scores.snapshot();
		scores.snapshot();
		when(clock.instant()).thenReturn(FILL.plusMillis(100));
		var idle = scores.snapshot().getLast().overall();
		assertEquals(new BigDecimal("50.0"), idle.topOfBookPercent());
		assertEquals(0, idle.attempts());
		assertEquals(0, idle.fills());
		assertNull(idle.fillPercent());
		assertNull(idle.rejectPercent());
		assertNull(idle.averageHoldMillis());
		assertNull(idle.p95HoldMillis());
		assertNull(idle.slippagePips());
		assertNull(idle.markout30sPips());
	}
}
