package com.lymanthorndike.fxaggregator.routing;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.lymanthorndike.fxaggregator.book.AggregatedBook;
import com.lymanthorndike.fxaggregator.book.BookBuilder;
import com.lymanthorndike.fxaggregator.book.BookSource;
import com.lymanthorndike.fxaggregator.pair.CurrencyPair;
import com.lymanthorndike.fxaggregator.provider.Ladder;
import com.lymanthorndike.fxaggregator.provider.LiquidityKind;
import com.lymanthorndike.fxaggregator.provider.Quote;

class OrderRouterTest {
	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-10T13:00:00Z"), ZoneOffset.UTC);
	private static final CurrencyPair PAIR = CurrencyPair.USD_JPY;

	private BookSource source(String id, int size, String bid, String ask, LiquidityKind kind) {
		var quote = new Quote(id + "-1", BigDecimal.valueOf(size), new BigDecimal(bid), new BigDecimal(ask));
		return new BookSource(id, Duration.ofSeconds(1), kind, new Ladder(id, PAIR, CLOCK.instant(), List.of(quote)));
	}

	private Order route(Side side, int size, BookSource... sources) throws InterruptedException {
		var book = BookBuilder.build(PAIR, CLOCK.instant(), List.of(sources));
		var router = new OrderRouter(new BestPrice(), (level, direction, amount) ->
				new OrderRouter.Decision(80, !level.providerId().equals("meridian"), CLOCK.instant()));
		return router.route("FXA-ORD-000001", () -> book, side, BigDecimal.valueOf(size), null);
	}

	@Test
	void reconsiderFullAmountWhenRejectionLeavesInsufficientSweep() throws Exception {
		var order = route(Side.BUY, 3,
				source("meridian", 1, "151.231", "151.240", LiquidityKind.SWEEPABLE),
				source("cedar", 2, "151.231", "151.242", LiquidityKind.SWEEPABLE),
				source("alder", 3, "151.231", "151.244", LiquidityKind.FULL_AMOUNT));
		assertEquals(Order.Status.FILLED, order.status());
		assertEquals(2, order.attempts().size());
		assertEquals("alder", order.attempts().getLast().provider());
		assertEquals(new BigDecimal("0.004"), order.attempts().getLast().slippage());
	}

	@Test
	void sweepsRefreshedLiquidityBeyondInitialDepthOnBothSides() throws Exception {
		var router = new OrderRouter(new BestPrice(), (level, side, size) -> new OrderRouter.Decision(80, true, CLOCK.instant()));
		var amount = BigDecimal.valueOf(50_000_000);
		for (var side : Side.values()) {
			var snapshots = IntStream.range(0, 50).mapToObj(this::refreshedBook).iterator();
			var order = router.route("FXA-ORD-000001", snapshots::next, side, amount, null);
			assertEquals(Order.Status.FILLED, order.status());
			assertEquals(amount, order.filledAmount());
			assertEquals(50, order.attempts().size());
			assertFalse(order.routingLimitReached());
		}
	}

	@Test
	void boundsRepeatedRejectsAndIntermittentFillsOnRefreshingBooks() throws Exception {
		for (int interval : List.of(37, 3, 1)) {
			var snapshots = IntStream.range(0, 50).mapToObj(this::refreshedBook).iterator();
			var router = new OrderRouter(new BestPrice(), (level, side, size) -> {
				int attempt = Integer.parseInt(level.quoteId().split("-")[1]) + 1;
				return new OrderRouter.Decision(80, attempt % interval == 0, CLOCK.instant());
			});
			var order = router.route("FXA-ORD-000001", snapshots::next, Side.BUY, BigDecimal.valueOf(1_000_000_000), null);
			assertTrue(order.routingLimitReached());
			assertEquals(interval == 37 ? 36 : 50, order.attempts().size());
			assertEquals(BigDecimal.valueOf(order.attempts().size() / interval * 1_000_000L), order.filledAmount());
			assertTrue(order.attempts().stream().mapToLong(Order.Attempt::holdMillis).sum() <= 4_000);
			assertEquals(interval == 37 ? Order.Status.REJECTED : Order.Status.PARTIALLY_FILLED, order.status());
		}
	}

	private AggregatedBook refreshedBook(int index) {
		var now = CLOCK.instant().plusMillis(80L * index);
		var quote = new Quote("cedar-" + index, BigDecimal.valueOf(1_000_000),
				new BigDecimal("151.231"), new BigDecimal("151.240"));
		var ladder = new Ladder("cedar", PAIR, now, List.of(quote));
		return BookBuilder.build(PAIR, now, List.of(new BookSource("cedar", Duration.ofSeconds(1),
				LiquidityKind.SWEEPABLE, ladder)));
	}

	@Test
	void usesFreshDepthAfterTheFirstHold() throws Exception {
		var first = source("cedar", 1, "151.231", "151.240", LiquidityKind.SWEEPABLE);
		var old = source("alder", 2, "151.231", "151.242", LiquidityKind.SWEEPABLE);
		var fresh = source("rowan", 2, "151.231", "151.246", LiquidityKind.SWEEPABLE);
		var books = List.of(BookBuilder.build(PAIR, CLOCK.instant(), List.of(first, old)),
				BookBuilder.build(PAIR, CLOCK.instant().plusMillis(100), List.of(first, fresh))).iterator();
		var router = new OrderRouter(new BestPrice(), (level, side, size) -> new OrderRouter.Decision(100, true, CLOCK.instant()));
		var order = router.route("FXA-ORD-000001", books::next, Side.BUY, BigDecimal.valueOf(3), null);
		assertEquals("rowan-1", order.attempts().getLast().quoteId());
		assertEquals(new BigDecimal("151.244"), order.vwap());
	}

	@Test
	void sweepsOppositeSideAndRoundsOnlyTheFinalAverage() throws Exception {
		var first = source("cedar", 2, "151.231", "151.240", LiquidityKind.SWEEPABLE);
		var second = source("alder", 4, "151.233", "151.245", LiquidityKind.SWEEPABLE);
		var buy = route(Side.BUY, 3, second, first);
		assertEquals(Order.Status.FILLED, buy.status());
		assertEquals(new BigDecimal("151.242"), buy.vwap());
		assertEquals("cedar", buy.attempts().getFirst().provider());
		assertEquals(BigDecimal.ONE, buy.attempts().getLast().amount());
		var sell = route(Side.SELL, 3, first, second);
		assertEquals("alder", sell.attempts().getFirst().provider());
		assertEquals(new BigDecimal("151.233"), sell.vwap());
	}

	@Test
	void fullAmountIsNeverUsedForTheRemainder() throws Exception {
		var full = source("halvorsen", 5, "151.233", "151.239", LiquidityKind.FULL_AMOUNT);
		var small = source("cedar", 2, "151.231", "151.240", LiquidityKind.SWEEPABLE);
		var order = route(Side.BUY, 4, small, full);
		assertEquals(1, order.attempts().size());
		assertEquals("halvorsen", order.attempts().getFirst().provider());
		assertEquals(BigDecimal.valueOf(4), order.filledAmount());
		var partial = route(Side.BUY, 6, full, small);
		assertEquals(Order.Status.PARTIALLY_FILLED, partial.status());
		assertFalse(partial.routingLimitReached());
		assertEquals(BigDecimal.TWO, partial.filledAmount());
		assertEquals(new BigDecimal("151.240"), partial.vwap());
	}

	@Test
	void fullAmountRemainsAvailableAfterARejectButNotAfterAPartialFill() throws Exception {
		var first = source("meridian", 3, "151.233", "151.239", LiquidityKind.SWEEPABLE);
		var full = source("halvorsen", 5, "151.231", "151.240", LiquidityKind.FULL_AMOUNT);
		var order = route(Side.BUY, 3, first, full);
		assertEquals(Order.Status.FILLED, order.status());
		assertEquals(2, order.attempts().size());
		assertEquals(new BigDecimal("0.001"), order.attempts().getLast().slippage());
		var better = source("cedar", 1, "151.231", "151.238", LiquidityKind.SWEEPABLE);
		var partial = route(Side.BUY, 3, better, first, full);
		assertEquals(Order.Status.PARTIALLY_FILLED, partial.status());
		assertEquals(BigDecimal.ONE, partial.filledAmount());
	}

	@Test
	void rejectedSellIsRetriedAcrossLevelsAgainstTheOriginalBid() throws Exception {
		var rejected = source("meridian", 3, "151.238", "151.240", LiquidityKind.SWEEPABLE);
		var order = route(Side.SELL, 3, rejected,
				source("cedar", 1, "151.234", "151.241", LiquidityKind.SWEEPABLE),
				source("alder", 4, "151.231", "151.242", LiquidityKind.SWEEPABLE));
		assertEquals(Order.Status.FILLED, order.status());
		assertEquals(new BigDecimal("151.232"), order.vwap());
		var reject = order.attempts().getFirst();
		assertFalse(reject.accepted());
		assertEquals(80, reject.holdMillis());
		assertNull(reject.fillPrice());
		assertEquals(new BigDecimal("0.004"), order.attempts().get(1).slippage());
		assertEquals(new BigDecimal("0.007"), order.attempts().getLast().slippage());
		var unfilled = route(Side.SELL, 3, rejected);
		assertEquals(Order.Status.REJECTED, unfilled.status());
		assertNull(unfilled.vwap());
	}
}
