package com.lymanthorndike.fxaggregator.book;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.lymanthorndike.fxaggregator.mock.MockProviders;
import com.lymanthorndike.fxaggregator.pair.CurrencyPair;
import com.lymanthorndike.fxaggregator.provider.Ladder;
import com.lymanthorndike.fxaggregator.provider.LiquidityKind;
import com.lymanthorndike.fxaggregator.provider.LiquidityProvider;
import com.lymanthorndike.fxaggregator.provider.Quote;

class BookBuilderTest {

	private static final Instant NOW = Instant.parse("2026-03-10T13:00:00Z");

	private static final Duration LIMIT = Duration.ofSeconds(1);

	@Test
	void mergesEveryProvidersLevelsBestFirstWithTiesInProviderOrder() {
		BookSource alder = source("alder", LiquidityKind.SWEEPABLE, NOW,
				level("ALD-1", 1, "1.08430", "1.08440"), level("ALD-2", 3, "1.08428", "1.08442"));
		BookSource birch = source("birch", LiquidityKind.FULL_AMOUNT, NOW,
				level("BIR-1", 5, "1.08431", "1.08439"), level("BIR-2", 10, "1.08428", "1.08442"));
		BookSource cedar = source("cedar", LiquidityKind.SWEEPABLE, NOW,
				level("CED-1", 2, "1.08430", "1.08441"));

		AggregatedBook book = BookBuilder.build(CurrencyPair.EUR_USD, NOW, List.of(cedar, birch, alder));

		assertEquals(List.of("BIR-1", "ALD-1", "CED-1", "ALD-2", "BIR-2"), quoteIds(book.bids()));
		assertEquals(List.of("BIR-1", "ALD-1", "CED-1", "ALD-2", "BIR-2"), quoteIds(book.asks()));
		assertEquals(new BigDecimal("1.08431"), book.bids().get(0).price());
		assertEquals(new BigDecimal("1.08439"), book.asks().get(0).price());
		for (int i = 1; i < book.bids().size(); i++) {
			assertTrue(BookBuilder.BIDS_BEST_FIRST.compare(book.bids().get(i - 1), book.bids().get(i)) < 0);
			assertTrue(BookBuilder.ASKS_BEST_FIRST.compare(book.asks().get(i - 1), book.asks().get(i)) < 0);
		}

		BookLevel birchTop = book.bids().get(0);
		assertEquals("birch", birchTop.providerId());
		assertEquals(new BigDecimal(5_000_000), birchTop.amount());
		assertEquals(LiquidityKind.FULL_AMOUNT, birchTop.liquidity());
		assertEquals(LiquidityKind.SWEEPABLE, book.bids().get(1).liquidity());
		assertTrue(book.bids().stream().allMatch(BookLevel::tradeable));

		assertEquals(BookState.NORMAL, book.state());
		assertEquals(List.of(), book.causedBy());
		assertEquals(List.of(), book.staleProviders());
		assertEquals(new BigDecimal("0.8"), book.topOfBook().spreadPips().orElseThrow());
		assertEquals(book.topOfBook(), book.rawTopOfBook());
	}

	@Test
	void theOrderDoesNotDependOnTheOrderProvidersAreGivenIn() {
		BookSource alder = source("alder", LiquidityKind.SWEEPABLE, NOW, level("ALD-1", 1, "1.08430", "1.08440"));
		BookSource birch = source("birch", LiquidityKind.SWEEPABLE, NOW, level("BIR-1", 1, "1.08430", "1.08440"));

		AggregatedBook one = BookBuilder.build(CurrencyPair.EUR_USD, NOW, List.of(alder, birch));
		AggregatedBook other = BookBuilder.build(CurrencyPair.EUR_USD, NOW, List.of(birch, alder));

		assertEquals(one.bids(), other.bids());
		assertEquals(one.asks(), other.asks());
	}

	@Test
	void theAggregatedSpreadIsNoWiderThanTheTightestProviders() {
		BookSource wideBid = source("alder", LiquidityKind.SWEEPABLE, NOW, level("ALD-1", 1, "1.08432", "1.08445"));
		BookSource tight = source("birch", LiquidityKind.SWEEPABLE, NOW, level("BIR-1", 1, "1.08430", "1.08436"));
		BookSource wideAsk = source("cedar", LiquidityKind.SWEEPABLE, NOW, level("CED-1", 1, "1.08425", "1.08435"));

		AggregatedBook book = BookBuilder.build(CurrencyPair.EUR_USD, NOW, List.of(wideBid, tight, wideAsk));

		assertEquals(new BigDecimal("0.3"), book.topOfBook().spreadPips().orElseThrow());
		assertEquals("alder", book.topOfBook().bid().orElseThrow().providerId());
		assertEquals("cedar", book.topOfBook().ask().orElseThrow().providerId());
	}

	@Test
	void spreadsInJpyPairsAreInHundredthsOfAYen() {
		BookSource alder = source(CurrencyPair.USD_JPY, "alder", NOW, level("ALD-1", 1, "151.250", "151.262"));

		AggregatedBook book = BookBuilder.build(CurrencyPair.USD_JPY, NOW, List.of(alder));

		assertEquals(new BigDecimal("1.2"), book.topOfBook().spreadPips().orElseThrow());
		assertEquals(3, book.bids().get(0).price().scale());
	}

	@Test
	void aProviderOlderThanItsStalenessLimitContributesNoLevels() {
		BookSource fresh = source("alder", LiquidityKind.SWEEPABLE, NOW.minusMillis(200),
				level("ALD-1", 1, "1.08430", "1.08440"));
		BookSource atLimit = source("birch", LiquidityKind.SWEEPABLE, NOW.minus(LIMIT),
				level("BIR-1", 1, "1.08431", "1.08441"));
		BookSource stale = source("cedar", LiquidityKind.SWEEPABLE, NOW.minus(LIMIT).minusMillis(1),
				level("CED-1", 1, "1.08435", "1.08437"));

		AggregatedBook book = BookBuilder.build(CurrencyPair.EUR_USD, NOW, List.of(fresh, atLimit, stale));

		assertEquals(List.of("cedar"), book.staleProviders());
		assertEquals(Set.of("alder", "birch"), providers(book.bids()));
		assertEquals(Set.of("alder", "birch"), providers(book.asks()));
		assertEquals("birch", book.topOfBook().bid().orElseThrow().providerId());
		assertEquals("alder", book.topOfBook().ask().orElseThrow().providerId());
	}

	@Test
	void aBookWhoseProvidersAreAllStaleIsEmpty() {
		Instant old = NOW.minusSeconds(5);
		BookSource alder = source("alder", LiquidityKind.SWEEPABLE, old, level("ALD-1", 1, "1.08430", "1.08440"));
		BookSource birch = source("birch", LiquidityKind.FULL_AMOUNT, old, level("BIR-1", 1, "1.08431", "1.08441"));

		AggregatedBook book = BookBuilder.build(CurrencyPair.EUR_USD, NOW, List.of(alder, birch));

		assertEquals(List.of("alder", "birch"), book.staleProviders());
		assertEquals(List.of(), book.bids());
		assertEquals(List.of(), book.asks());
		assertEquals(BookState.NORMAL, book.state());
		assertFalse(book.topOfBook().bid().isPresent());
		assertFalse(book.topOfBook().ask().isPresent());
		assertFalse(book.topOfBook().spreadPips().isPresent());
	}

	@Test
	void aBookWithNoProvidersIsEmpty() {
		AggregatedBook book = BookBuilder.build(CurrencyPair.EUR_USD, NOW, List.of());

		assertEquals(List.of(), book.bids());
		assertEquals(BookState.NORMAL, book.state());
		assertFalse(book.topOfBook().spreadPips().isPresent());
	}

	@Test
	void aLockedBookIsMarkedWithTheProviderFurthestFromTheOthers() {
		BookSource alder = source("alder", LiquidityKind.SWEEPABLE, NOW, level("ALD-1", 1, "1.08430", "1.08440"));
		BookSource birch = source("birch", LiquidityKind.SWEEPABLE, NOW, level("BIR-1", 1, "1.08440", "1.08450"));
		BookSource cedar = source("cedar", LiquidityKind.SWEEPABLE, NOW, level("CED-1", 1, "1.08431", "1.08441"));

		AggregatedBook book = BookBuilder.build(CurrencyPair.EUR_USD, NOW, List.of(alder, birch, cedar));

		assertEquals(BookState.LOCKED, book.state());
		assertEquals(List.of("birch"), book.causedBy());
		assertEquals(new BigDecimal("0.0"), book.topOfBook().spreadPips().orElseThrow());
		assertEquals(book.topOfBook(), book.rawTopOfBook());
		assertTrue(book.bids().stream().allMatch(BookLevel::tradeable));
	}

	@Test
	void aCrossedBookHoldsTheOutlierOutOfTheTradeableTopOfBook() {
		BookSource alder = source("alder", LiquidityKind.SWEEPABLE, NOW, level("ALD-1", 1, "1.08430", "1.08440"),
				level("ALD-2", 3, "1.08428", "1.08442"));
		BookSource birch = source("birch", LiquidityKind.SWEEPABLE, NOW, level("BIR-1", 1, "1.08445", "1.08455"),
				level("BIR-2", 3, "1.08443", "1.08457"));
		BookSource cedar = source("cedar", LiquidityKind.SWEEPABLE, NOW, level("CED-1", 1, "1.08431", "1.08441"));

		AggregatedBook book = BookBuilder.build(CurrencyPair.EUR_USD, NOW, List.of(alder, birch, cedar));

		assertEquals(BookState.CROSSED, book.state());
		assertEquals(List.of("birch"), book.causedBy());

		assertEquals(new BigDecimal("1.08445"), book.rawTopOfBook().bid().orElseThrow().price());
		assertEquals(new BigDecimal("-0.5"), book.rawTopOfBook().spreadPips().orElseThrow());
		assertFalse(book.rawTopOfBook().bid().orElseThrow().tradeable());
		assertTrue(book.rawTopOfBook().ask().orElseThrow().tradeable());

		BookLevel bid = book.topOfBook().bid().orElseThrow();
		BookLevel ask = book.topOfBook().ask().orElseThrow();
		assertEquals("cedar", bid.providerId());
		assertEquals("alder", ask.providerId());
		assertTrue(bid.price().compareTo(ask.price()) < 0);
		assertEquals(new BigDecimal("0.9"), book.topOfBook().spreadPips().orElseThrow());

		// The outlier's levels stay in the book, marked as not tradeable.
		assertEquals(5, book.bids().size());
		for (BookLevel level : book.bids()) {
			assertEquals(!level.providerId().equals("birch"), level.tradeable(), level.quoteId());
		}
		for (BookLevel level : book.asks()) {
			assertEquals(!level.providerId().equals("birch"), level.tradeable(), level.quoteId());
		}
	}

	@Test
	void aCrossedBookHoldsOutEveryOutlierUntilItIsNoLongerCrossed() {
		BookSource alder = source("alder", LiquidityKind.SWEEPABLE, NOW, level("ALD-1", 1, "1.08430", "1.08440"));
		BookSource birch = source("birch", LiquidityKind.SWEEPABLE, NOW, level("BIR-1", 1, "1.08445", "1.08455"));
		BookSource cedar = source("cedar", LiquidityKind.SWEEPABLE, NOW, level("CED-1", 1, "1.08431", "1.08441"));
		BookSource dogwood = source("dogwood", LiquidityKind.SWEEPABLE, NOW,
				level("DOG-1", 1, "1.08420", "1.08428"));
		BookSource elm = source("elm", LiquidityKind.SWEEPABLE, NOW, level("ELM-1", 1, "1.08432", "1.08439"));

		AggregatedBook book = BookBuilder.build(CurrencyPair.EUR_USD, NOW,
				List.of(alder, birch, cedar, dogwood, elm));

		assertEquals(BookState.CROSSED, book.state());
		assertEquals(List.of("birch", "dogwood"), book.causedBy());
		assertEquals("elm", book.topOfBook().bid().orElseThrow().providerId());
		assertEquals("elm", book.topOfBook().ask().orElseThrow().providerId());
		assertEquals(new BigDecimal("0.7"), book.topOfBook().spreadPips().orElseThrow());
	}

	@Test
	void whenTwoProvidersAreEquallyFarOutTheOlderQuoteIsTheOutlier() {
		BookSource alder = source("alder", LiquidityKind.SWEEPABLE, NOW.minusMillis(400),
				level("ALD-1", 1, "1.08440", "1.08450"));
		BookSource birch = source("birch", LiquidityKind.SWEEPABLE, NOW, level("BIR-1", 1, "1.08430", "1.08438"));

		AggregatedBook book = BookBuilder.build(CurrencyPair.EUR_USD, NOW, List.of(alder, birch));

		assertEquals(BookState.CROSSED, book.state());
		assertEquals(List.of("alder"), book.causedBy());
		assertEquals("birch", book.topOfBook().bid().orElseThrow().providerId());
	}

	@Test
	void rejectsALadderForAnotherPairOrTwoFromOneProvider() {
		BookSource alder = source("alder", LiquidityKind.SWEEPABLE, NOW, level("ALD-1", 1, "1.08430", "1.08440"));
		BookSource yen = source(CurrencyPair.USD_JPY, "birch", NOW, level("BIR-1", 1, "151.250", "151.262"));

		assertThrows(IllegalArgumentException.class,
				() -> BookBuilder.build(CurrencyPair.EUR_USD, NOW, List.of(alder, yen)));
		assertThrows(IllegalArgumentException.class,
				() -> BookBuilder.build(CurrencyPair.EUR_USD, NOW, List.of(alder, alder)));
	}

	// The service's own providers, over an hour of instants: the tradeable top of book is
	// never crossed and never wider than the tightest provider in it, and stale providers
	// contribute nothing.
	@Test
	void theServicesProvidersAlwaysGiveATradeableBook() {
		for (long second = 0; second < 3_600; second += 3) {
			for (long millis : new long[] { 0, 137, 512, 871 }) {
				Instant at = NOW.plusSeconds(second).plusMillis(millis);
				List<LiquidityProvider> providers = MockProviders.create(Clock.fixed(at, ZoneOffset.UTC));
				for (CurrencyPair pair : CurrencyPair.values()) {
					List<BookSource> sources = new ArrayList<>();
					for (LiquidityProvider provider : providers) {
						Ladder ladder = provider.ladder(pair).orElseThrow();
						sources.add(new BookSource(provider.id(), provider.config().stalenessLimit(),
								provider.config().liquidity(), ladder));
					}
					AggregatedBook book = BookBuilder.build(pair, at, sources);
					checkTradeable(book, sources, at);
				}
			}
		}
	}

	private static void checkTradeable(AggregatedBook book, List<BookSource> sources, Instant at) {
		String context = book.pair().symbol() + " at " + at;
		BookLevel bid = book.topOfBook().bid().orElseThrow();
		BookLevel ask = book.topOfBook().ask().orElseThrow();
		assertTrue(bid.price().compareTo(ask.price()) <= 0, "tradeable top crossed: " + context);
		for (BookSource source : sources) {
			boolean stale = book.staleProviders().contains(source.providerId());
			assertEquals(BookBuilder.isStale(source, at), stale, context);
			boolean inBook = book.bids().stream().anyMatch(level -> level.providerId().equals(source.providerId()));
			assertEquals(!stale, inBook, context);
			boolean heldOut = book.state() == BookState.CROSSED && book.causedBy().contains(source.providerId());
			boolean tradeable = !stale && !heldOut;
			if (tradeable) {
				BigDecimal spread = TopOfBook.pips(book.pair(), source.ladder().top().spread());
				assertTrue(book.topOfBook().spreadPips().orElseThrow().compareTo(spread) <= 0,
						"wider than " + source.providerId() + ": " + context);
			}
		}
		for (BookLevel level : book.bids()) {
			assertEquals(book.pair().scale(), level.price().scale(), context);
		}
	}

	private static BookSource source(String provider, LiquidityKind liquidity, Instant updatedAt, Quote... levels) {
		return new BookSource(provider, LIMIT, liquidity,
				new Ladder(provider, CurrencyPair.EUR_USD, updatedAt, List.of(levels)));
	}

	private static BookSource source(CurrencyPair pair, String provider, Instant updatedAt, Quote... levels) {
		return new BookSource(provider, LIMIT, LiquidityKind.SWEEPABLE,
				new Ladder(provider, pair, updatedAt, List.of(levels)));
	}

	private static Quote level(String quoteId, long millions, String bid, String ask) {
		return new Quote(quoteId, BigDecimal.valueOf(millions * 1_000_000), new BigDecimal(bid), new BigDecimal(ask));
	}

	private static List<String> quoteIds(List<BookLevel> levels) {
		return levels.stream().map(BookLevel::quoteId).toList();
	}

	private static Set<String> providers(List<BookLevel> levels) {
		return levels.stream().map(BookLevel::providerId).collect(Collectors.toSet());
	}

}
