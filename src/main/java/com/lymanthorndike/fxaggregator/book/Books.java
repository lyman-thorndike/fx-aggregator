package com.lymanthorndike.fxaggregator.book;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import com.lymanthorndike.fxaggregator.pair.CurrencyPair;
import com.lymanthorndike.fxaggregator.provider.LiquidityProvider;
import com.lymanthorndike.fxaggregator.provider.ProviderRegistry;

public record Books(ProviderRegistry registry, Clock clock) {

	public AggregatedBook snapshot(CurrencyPair pair) {
		return snapshot(pair, clock.instant());
	}

	public AggregatedBook snapshot(CurrencyPair pair, Instant asOf) {
		List<BookSource> sources = new ArrayList<>();
		for (LiquidityProvider provider : registry.all()) {
			if (provider.pairs().contains(pair)) {
				provider.ladder(pair, asOf)
					.ifPresent(ladder -> sources.add(new BookSource(provider.id(), provider.config().stalenessLimit(),
							provider.config().liquidity(), ladder)));
			}
		}
		return BookBuilder.build(pair, asOf, sources);
	}

}
