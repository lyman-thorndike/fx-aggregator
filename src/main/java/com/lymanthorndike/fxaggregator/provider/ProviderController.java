package com.lymanthorndike.fxaggregator.provider;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.lymanthorndike.fxaggregator.flags.FeatureFlags;
import com.lymanthorndike.fxaggregator.pair.CurrencyPair;

/** Read-only view of the liquidity providers and their current ladders. */
@RestController
@RequestMapping("/api/providers")
@RegisterReflectionForBinding({
		ProviderController.ProviderSummary.class,
		ProviderController.LadderView.class,
		ProviderController.LevelView.class })
class ProviderController {

	private final ProviderRegistry registry;

	private final FeatureFlags flags;

	ProviderController(ProviderRegistry registry, FeatureFlags flags) {
		this.registry = registry;
		this.flags = flags;
	}

	@GetMapping
	List<ProviderSummary> providers() {
		boolean showTypes = flags.enabled("book-show-provider-types", true, FeatureFlags.SERVICE);
		return registry.all().stream().map(provider -> ProviderSummary.of(provider, showTypes)).toList();
	}

	@GetMapping("/{id}/quotes/{pair}")
	LadderView quotes(@PathVariable String id, @PathVariable String pair) {
		LiquidityProvider provider = registry.byId(id)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No provider " + id));
		CurrencyPair currencyPair = CurrencyPair.fromCode(pair)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No currency pair " + pair));
		Ladder ladder = provider.ladder(currencyPair)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
					provider.name() + " does not quote " + currencyPair.symbol()));
		return LadderView.of(ladder);
	}

	record ProviderSummary(String id, String name, @JsonInclude(JsonInclude.Include.NON_NULL) ProviderType type,
			List<String> pairs, ExecutionStyle execution) {

		static ProviderSummary of(LiquidityProvider provider, boolean showTypes) {
			return new ProviderSummary(provider.id(), provider.name(), showTypes ? provider.config().type() : null,
					provider.pairs().stream().map(CurrencyPair::symbol).toList(),
					provider.config().execution());
		}

	}

	record LadderView(String provider, String pair, Instant updatedAt, List<LevelView> levels) {

		static LadderView of(Ladder ladder) {
			return new LadderView(ladder.providerId(), ladder.pair().symbol(), ladder.updatedAt(),
					ladder.levels().stream().map(LevelView::of).toList());
		}

	}

	record LevelView(String quoteId, BigDecimal amount, BigDecimal bid, BigDecimal ask) {

		static LevelView of(Quote quote) {
			return new LevelView(quote.quoteId(), quote.amount(), quote.bid(), quote.ask());
		}

	}

}
