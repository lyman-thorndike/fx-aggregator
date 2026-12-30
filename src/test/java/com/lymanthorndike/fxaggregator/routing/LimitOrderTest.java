package com.lymanthorndike.fxaggregator.routing;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.lymanthorndike.fxaggregator.book.BookBuilder;
import com.lymanthorndike.fxaggregator.book.BookSource;
import com.lymanthorndike.fxaggregator.book.Books;
import com.lymanthorndike.fxaggregator.client.Client;
import com.lymanthorndike.fxaggregator.client.Clients;
import com.lymanthorndike.fxaggregator.mock.MockProviders;
import com.lymanthorndike.fxaggregator.pair.CurrencyPair;
import com.lymanthorndike.fxaggregator.provider.Ladder;
import com.lymanthorndike.fxaggregator.provider.LiquidityKind;
import com.lymanthorndike.fxaggregator.provider.ProviderRegistry;
import com.lymanthorndike.fxaggregator.provider.Quote;
import com.lymanthorndike.fxaggregator.routing.Order.TimeInForce;
import com.lymanthorndike.fxaggregator.scorecard.Scorecards;

class LimitOrderTest {
	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-10T13:00:00Z"), ZoneOffset.UTC);
	private static final CurrencyPair PAIR = CurrencyPair.USD_JPY;

	private Order route(Side side, TimeInForce policy, int size, boolean rejectSecond) throws Exception {
		var quotes = List.of(
				new Quote("a", BigDecimal.ONE, new BigDecimal("151.230"), new BigDecimal("151.240")),
				new Quote("b", BigDecimal.ONE, new BigDecimal("151.228"), new BigDecimal("151.242")),
				new Quote("c", BigDecimal.TEN, new BigDecimal("151.227"), new BigDecimal("151.243")));
		var ladder = new Ladder("cedar", PAIR, CLOCK.instant(), quotes);
		var source = new BookSource("cedar", Duration.ofSeconds(1), LiquidityKind.SWEEPABLE, ladder);
		var book = BookBuilder.build(PAIR, CLOCK.instant(), List.of(source));
		var limit = new BigDecimal(side == Side.BUY ? "151.242" : "151.228");
		var router = new OrderRouter(new BestPrice(), (level, direction, amount) -> {
			assertTrue(size <= 2 || policy != TimeInForce.FOK, "Insufficient depth must not reach a provider");
			assertNotEquals("c", level.quoteId());
			return new OrderRouter.Decision(20, !rejectSecond || !level.quoteId().equals("b"), CLOCK.instant());
		});
		return router.route("FXA-ORD-000001", book, () -> book, side, BigDecimal.valueOf(size), null, limit, policy);
	}

	@Test
	void iocIncludesTheLimitAndCancelsTheRest() throws Exception {
		for (var side : Side.values()) {
			var order = route(side, TimeInForce.IOC, 3, false);
			assertEquals(Order.Status.PARTIALLY_FILLED, order.status());
			assertEquals(BigDecimal.TWO, order.filledAmount());
			assertEquals(BigDecimal.ONE, order.cancelledAmount());
			assertEquals(Order.Reason.INSUFFICIENT_LIQUIDITY, order.unfilledReason());
		}
	}

	@Test
	void fokChecksDepthBeforeRequestingAndSweepsAtTheBetterAverage() throws Exception {
		for (var side : Side.values()) {
			var killed = route(side, TimeInForce.FOK, 3, false);
			assertEquals(Order.Status.CANCELLED, killed.status());
			assertTrue(killed.attempts().isEmpty());
			var filled = route(side, TimeInForce.FOK, 2, false);
			assertEquals(Order.Status.FILLED, filled.status());
			assertEquals(new BigDecimal(side == Side.BUY ? "151.241" : "151.229"), filled.vwap());
		}
	}

	@Test
	void lastLookCannotCrossLimitOrLeavePartialFokFills() throws Exception {
		for (var policy : TimeInForce.values()) {
			var order = route(Side.BUY, policy, 2, true);
			assertEquals(2, order.attempts().size());
			assertEquals(Order.Reason.LAST_LOOK_REJECT, order.unfilledReason());
			if (policy == TimeInForce.FOK) {
				assertEquals(BigDecimal.ZERO, order.filledAmount());
				assertEquals(BigDecimal.TWO, order.cancelledAmount());
				assertNull(order.vwap());
				assertTrue(order.attempts().stream().allMatch(attempt -> attempt.fillPrice() == null));
				var books = new Books(new ProviderRegistry(MockProviders.create(CLOCK)), CLOCK);
				var scores = new Scorecards(List.of("cedar"), CLOCK, books::snapshot);
				scores.record(order);
				var metrics = scores.snapshot().getFirst().overall();
				assertEquals(0, metrics.fills());
				assertEquals(new BigDecimal("50.0"), metrics.rejectPercent());
				assertNull(metrics.slippagePips());
			} else {
				assertEquals(BigDecimal.ONE, order.filledAmount());
			}
		}
	}

	@Test
	void refreshedBidBelowSellLimitIsNeverRequested() throws Exception {
		var first = new Quote("first", BigDecimal.ONE, new BigDecimal("151.230"), new BigDecimal("151.240"));
		var next = new Quote("next", BigDecimal.ONE, new BigDecimal("151.229"), new BigDecimal("151.240"));
		var books = List.of(first, next).stream().map(quote -> {
			var ladder = new Ladder("cedar", PAIR, CLOCK.instant(), List.of(quote));
			var source = new BookSource("cedar", Duration.ofSeconds(1), LiquidityKind.SWEEPABLE, ladder);
			return BookBuilder.build(PAIR, CLOCK.instant(), List.of(source));
		}).toList();
		var router = new OrderRouter(new BestPrice(), (level, side, size) -> {
			assertEquals("first", level.quoteId());
			return new OrderRouter.Decision(20, false, CLOCK.instant());
		});
		for (var policy : TimeInForce.values()) {
			var order = router.route("FXA-ORD-000002", books.getFirst(), books::getLast, Side.SELL,
					BigDecimal.ONE, null, first.bid(), policy);
			assertEquals(1, order.attempts().size());
			assertEquals(Order.Status.CANCELLED, order.status());
		}
	}

	@Test
	void rejectsBeyondOneHundredPipsButAllowsTheBoundary() throws Exception {
		var providers = new ProviderRegistry(MockProviders.create(CLOCK));
		var books = new Books(providers, CLOCK);
		var clients = new Clients(List.of(new Client("FXA-CLI-000001", "Corvane Partners", "hedge fund", 1)));
		var scores = new Scorecards(providers.all().stream().map(provider -> provider.id()).toList(), CLOCK, books::snapshot);
		var mvc = MockMvcBuilders.standaloneSetup(new OrderController(books, providers, CLOCK, clients, scores)).build();
		for (var pair : List.of(PAIR, CurrencyPair.EUR_USD)) {
			var top = books.snapshot(pair).topOfBook();
			for (var side : Side.values()) {
				var best = (side == Side.BUY ? top.ask() : top.bid()).orElseThrow().price();
				var tick = BigDecimal.valueOf(side == Side.BUY ? -1 : 1, pair.scale());
				var boundary = best.add(tick.movePointRight(3));
				var ticket = """
						{"pair":"%s","side":"%s","amount":1,"clientId":"FXA-CLI-000001","limitPrice":%%s,"timeInForce":"FOK"}
						""".formatted(pair.symbol(), side);
				mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
						.content(ticket.formatted(boundary.add(tick)))).andExpect(status().isBadRequest());
				mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
						.content(ticket.formatted(boundary))).andExpect(status().isCreated())
						.andExpect(jsonPath("$.status").value("CANCELLED"))
						.andExpect(jsonPath("$.timeInForce").value("FOK"))
						.andExpect(jsonPath("$.cancelledAmount").value(1));
			}
		}
	}
}
