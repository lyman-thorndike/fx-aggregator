package com.lymanthorndike.fxaggregator.mock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.lymanthorndike.fxaggregator.pair.CurrencyPair;
import com.lymanthorndike.fxaggregator.provider.ExecutionStyle;
import com.lymanthorndike.fxaggregator.provider.Ladder;
import com.lymanthorndike.fxaggregator.provider.LiquidityProvider;
import com.lymanthorndike.fxaggregator.provider.ProviderType;
import com.lymanthorndike.fxaggregator.provider.Quote;

// The providers here are the service's mock ones; these tests check they behave like
// real providers would.
class MockProvidersTest {

	private static final Instant START = Instant.parse("2026-03-10T13:00:00Z");

	private static final BigDecimal TEN = BigDecimal.TEN;

	private final SettableClock clock = new SettableClock(START);

	private final List<LiquidityProvider> providers = MockProviders.create(clock);

	private final Map<String, LiquidityProvider> byId = providers.stream()
		.collect(Collectors.toMap(LiquidityProvider::id, Function.identity()));

	@Test
	void theFiveProvidersHaveTheirTypesAndExecution() {
		assertEquals(List.of("Halvorsen Bank", "Meridian Securities", "Castellan Markets", "Northgate Liquidity",
				"Ashby & Rowe"), providers.stream().map(LiquidityProvider::name).toList());
		assertEquals(ProviderType.BANK, byId.get("halvorsen").config().type());
		assertEquals(ProviderType.NON_BANK_MARKET_MAKER, byId.get("meridian").config().type());
		assertEquals(ProviderType.BANK, byId.get("castellan").config().type());
		assertEquals(ProviderType.NON_BANK_MARKET_MAKER, byId.get("northgate").config().type());
		assertEquals(ProviderType.BANK, byId.get("ashby-rowe").config().type());
		assertEquals(ExecutionStyle.FIRM, byId.get("halvorsen").config().execution());
		assertEquals(ExecutionStyle.LAST_LOOK, byId.get("meridian").config().execution());
		for (LiquidityProvider provider : providers) {
			assertEquals(List.of(CurrencyPair.values()), provider.pairs());
		}
	}

	@Test
	void everyQuoteHasBidBelowAskAtThePairsScaleAndLaddersWorsenWithSize() {
		forEachSecond(Duration.ofHours(1), Duration.ofSeconds(7), () -> {
			for (LiquidityProvider provider : providers) {
				for (CurrencyPair pair : CurrencyPair.values()) {
					Ladder ladder = ladder(provider, pair);
					assertTrue(ladder.levels().size() >= 3, "at least three levels");
					Quote previous = null;
					for (Quote quote : ladder.levels()) {
						assertTrue(quote.bid().compareTo(quote.ask()) < 0, "bid below ask");
						assertEquals(pair.scale(), quote.bid().scale(), pair + " bid scale");
						assertEquals(pair.scale(), quote.ask().scale(), pair + " ask scale");
						if (previous != null) {
							assertTrue(quote.amount().compareTo(previous.amount()) > 0, "size increases");
							assertTrue(quote.ask().compareTo(previous.ask()) >= 0, "ask at or above previous");
							assertTrue(quote.bid().compareTo(previous.bid()) <= 0, "bid at or below previous");
						}
						previous = quote;
					}
				}
			}
		});
	}

	@Test
	void pricesAreAtBelievableLevels() {
		assertBetween(ladder(byId.get("ashby-rowe"), CurrencyPair.EUR_USD).top().bid(), "1.0", "1.2");
		assertBetween(ladder(byId.get("ashby-rowe"), CurrencyPair.USD_JPY).top().bid(), "140", "160");
		assertBetween(ladder(byId.get("ashby-rowe"), CurrencyPair.EUR_JPY).top().bid(), "150", "175");
		assertBetween(ladder(byId.get("ashby-rowe"), CurrencyPair.EUR_GBP).top().bid(), "0.8", "0.9");
	}

	@Test
	void tightProvidersQuoteEurUsdUnderHalfAPipAndHalvorsenWider() {
		int samples = 0;
		int meridianTight = 0;
		int northgateTight = 0;
		int halvorsenInRange = 0;
		for (int second = 0; second < 3_600; second += 5) {
			clock.set(START.plusSeconds(second));
			samples++;
			if (spreadPips(byId.get("meridian")).compareTo(new BigDecimal("0.5")) < 0) {
				meridianTight++;
			}
			if (spreadPips(byId.get("northgate")).compareTo(new BigDecimal("0.5")) < 0) {
				northgateTight++;
			}
			BigDecimal halvorsen = spreadPips(byId.get("halvorsen"));
			if (halvorsen.compareTo(new BigDecimal("0.6")) >= 0 && halvorsen.compareTo(new BigDecimal("1.2")) <= 0) {
				halvorsenInRange++;
			}
		}
		assertTrue(meridianTight >= samples * 0.9, "Meridian tight " + meridianTight + "/" + samples);
		assertTrue(northgateTight >= samples * 0.9, "Northgate tight " + northgateTight + "/" + samples);
		assertTrue(halvorsenInRange >= samples * 0.9, "Halvorsen 0.6 to 1.2 " + halvorsenInRange + "/" + samples);
	}

	@Test
	void aFixedClockGivesIdenticalQuotes() {
		List<LiquidityProvider> fixed = MockProviders.create(Clock.fixed(START.plusMillis(123_456), ZoneOffset.UTC));
		for (LiquidityProvider provider : fixed) {
			for (CurrencyPair pair : CurrencyPair.values()) {
				assertEquals(ladder(provider, pair), ladder(provider, pair));
			}
		}
	}

	@Test
	void aRestartQuotesTheSamePricesForTheSameInstant() {
		clock.set(START.plusSeconds(1_234));
		List<LiquidityProvider> restarted = MockProviders.create(Clock.fixed(clock.instant(), ZoneOffset.UTC));
		for (int i = 0; i < providers.size(); i++) {
			for (CurrencyPair pair : CurrencyPair.values()) {
				assertEquals(ladder(providers.get(i), pair), ladder(restarted.get(i), pair));
			}
		}
	}

	@Test
	void pricesMoveAndQuoteIdsChangeAsTheClockAdvances() {
		LiquidityProvider meridian = byId.get("meridian");
		Ladder before = ladder(meridian, CurrencyPair.EUR_USD);
		clock.advance(Duration.ofMinutes(5));
		Ladder after = ladder(meridian, CurrencyPair.EUR_USD);
		assertNotEquals(before.top().quoteId(), after.top().quoteId());
		assertNotEquals(before, after);
	}

	@Test
	void midsMoveByAFewPipsPerSecondAtMostOnMajors() {
		MarketModel market = new MarketModel(MockProviders.SEED);
		for (CurrencyPair pair : CurrencyPair.values()) {
			if (pair.isCross()) {
				continue;
			}
			BigDecimal pip = BigDecimal.ONE.movePointLeft(pair.scale() - 1);
			BigDecimal previous = market.mid(pair, START);
			boolean moved = false;
			for (int second = 1; second <= 3_600; second++) {
				BigDecimal mid = market.mid(pair, START.plusSeconds(second));
				BigDecimal stepPips = mid.subtract(previous).abs().divide(pip);
				assertTrue(stepPips.compareTo(new BigDecimal("3")) <= 0,
						pair + " moved " + stepPips + " pips in a second at " + second);
				moved |= stepPips.signum() > 0;
				previous = mid;
			}
			assertTrue(moved, pair + " never moved");
		}
	}

	@Test
	void overAnHourTwoProvidersAreLockedOrCrossedAtLeastOnce() {
		int lockedOrCrossed = 0;
		int instants = 0;
		for (int second = 0; second < 3_600; second++) {
			clock.set(START.plusSeconds(second));
			for (CurrencyPair pair : CurrencyPair.values()) {
				instants++;
				List<Quote> tops = providers.stream().map(provider -> ladder(provider, pair).top()).toList();
				BigDecimal bestBid = tops.stream().map(Quote::bid).max(BigDecimal::compareTo).orElseThrow();
				BigDecimal bestAsk = tops.stream().map(Quote::ask).min(BigDecimal::compareTo).orElseThrow();
				if (bestBid.compareTo(bestAsk) >= 0) {
					lockedOrCrossed++;
				}
			}
		}
		assertTrue(lockedOrCrossed > 0, "no locked or crossed book in an hour");
		assertTrue(lockedOrCrossed < instants / 2, "providers disagree most of the time: " + lockedOrCrossed
				+ " of " + instants);
	}

	@Test
	void northgateGoesStaleForLongerThanItsLimitAndTheOthersDoNot() {
		for (LiquidityProvider provider : providers) {
			Duration limit = provider.config().stalenessLimit();
			Duration longest = Duration.ZERO;
			for (long millis = 0; millis < 3_600_000; millis += 250) {
				clock.set(START.plusMillis(millis));
				for (CurrencyPair pair : CurrencyPair.values()) {
					Duration age = Duration.between(ladder(provider, pair).updatedAt(), clock.instant());
					assertTrue(!age.isNegative(), "updated in the future");
					if (age.compareTo(longest) > 0) {
						longest = age;
					}
				}
			}
			if (provider.id().equals("northgate")) {
				assertTrue(longest.compareTo(limit) > 0, "Northgate never went stale; longest " + longest);
			}
			else {
				assertTrue(longest.compareTo(limit) <= 0, provider.name() + " went stale for " + longest);
			}
		}
	}

	@Test
	void aStaleLadderStaysFrozenUntilAnUpdateAfterThePeriod() {
		long start = START.toEpochMilli();
		MockLiquidityProvider northgate = (MockLiquidityProvider) byId.get("northgate");
		for (CurrencyPair pair : List.of(CurrencyPair.EUR_USD, CurrencyPair.EUR_GBP)) {
			long previous = northgate.lastUpdate(pair, start);
			for (long now = start + 10; now < start + 3_600_000; now += 10) {
				long latest = northgate.lastUpdate(pair, now);
				if (latest != previous) {
					assertTrue(latest > now - 10, pair + " reported an update at " + latest + " first seen at "
							+ now);
				}
				previous = latest;
			}
		}
	}

	@Test
	void quoteIdsLookLikeProductionReferences() {
		for (LiquidityProvider provider : providers) {
			for (Quote quote : ladder(provider, CurrencyPair.USD_JPY).levels()) {
				assertTrue(quote.quoteId().matches("[A-Z]{3}-USDJPY-[0-9A-F]+-[0-9]+"), quote.quoteId());
			}
		}
	}

	private BigDecimal spreadPips(LiquidityProvider provider) {
		BigDecimal pip = TEN.pow(4);
		return ladder(provider, CurrencyPair.EUR_USD).top().spread().multiply(pip);
	}

	private void forEachSecond(Duration span, Duration step, Runnable check) {
		for (Instant at = START; at.isBefore(START.plus(span)); at = at.plus(step)) {
			clock.set(at);
			check.run();
		}
	}

	private static Ladder ladder(LiquidityProvider provider, CurrencyPair pair) {
		return provider.ladder(pair).orElseThrow();
	}

	private static void assertBetween(BigDecimal value, String low, String high) {
		assertTrue(value.compareTo(new BigDecimal(low)) > 0 && value.compareTo(new BigDecimal(high)) < 0,
				value + " not between " + low + " and " + high);
	}

}
