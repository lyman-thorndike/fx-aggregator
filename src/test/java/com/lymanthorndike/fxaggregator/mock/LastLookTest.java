package com.lymanthorndike.fxaggregator.mock;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import com.lymanthorndike.fxaggregator.pair.CurrencyPair;
import com.lymanthorndike.fxaggregator.provider.ProviderRegistry;
import com.lymanthorndike.fxaggregator.routing.Side;

class LastLookTest {
	@Test
	void rejectsClusterOnFastAdverseMovesAndFirmQuotesAlwaysFill() {
		var clock = Clock.fixed(Instant.parse("2026-03-10T13:00:00Z"), ZoneOffset.UTC);
		var providers = new ProviderRegistry(MockProviders.create(clock));
		var market = new MarketModel(MockProviders.SEED);
		var pair = CurrencyPair.EUR_USD;
		var meridian = providers.byId("meridian").orElseThrow();
		int rejects = 0;
		int others = 0;
		for (int tick = 0; tick < 3000; tick++) {
			var start = clock.instant().plusMillis(100L * tick);
			var move = market.mid(pair, start.plusMillis(80)).subtract(market.mid(pair, start));
			for (Side side : Side.values()) {
				assertTrue(providers.byId("halvorsen").orElseThrow().accepts(pair, side, start));
				if (!meridian.accepts(pair, side, start)) {
					rejects++;
					assertTrue(side.cost(BigDecimal.ZERO, move).compareTo(new BigDecimal("0.000001")) > 0);
				}
				for (var provider : providers.all()) {
					if (provider != meridian && !provider.accepts(pair, side, start)) {
						others++;
					}
				}
			}
		}
		assertTrue(rejects > 300 && rejects > 2 * others);
	}
}
