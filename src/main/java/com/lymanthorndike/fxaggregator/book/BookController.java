package com.lymanthorndike.fxaggregator.book;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.lymanthorndike.fxaggregator.pair.CurrencyPair;
import com.lymanthorndike.fxaggregator.provider.LiquidityKind;
import com.lymanthorndike.fxaggregator.provider.LiquidityProvider;
import com.lymanthorndike.fxaggregator.provider.ProviderRegistry;

/** The aggregated book for each pair, as it is at the moment of the request. */
@RestController
@RequestMapping("/api/book")
@RegisterReflectionForBinding({
		BookController.BookView.class,
		BookController.PairTopView.class,
		BookController.TopView.class,
		BookController.LevelView.class })
class BookController {

	private final ProviderRegistry registry;

	private final Clock clock;

	BookController(ProviderRegistry registry, Clock clock) {
		this.registry = registry;
		this.clock = clock;
	}

	@GetMapping
	List<PairTopView> topOfBook() {
		return Arrays.stream(CurrencyPair.values()).map(pair -> PairTopView.of(book(pair))).toList();
	}

	@GetMapping("/{pair}")
	BookView book(@PathVariable String pair) {
		CurrencyPair currencyPair = CurrencyPair.fromCode(pair)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No currency pair " + pair));
		return BookView.of(book(currencyPair));
	}

	private AggregatedBook book(CurrencyPair pair) {
		List<BookSource> sources = new ArrayList<>();
		for (LiquidityProvider provider : registry.all()) {
			if (provider.pairs().contains(pair)) {
				provider.ladder(pair)
					.ifPresent(ladder -> sources.add(new BookSource(provider.id(), provider.config().stalenessLimit(),
							provider.config().liquidity(), ladder)));
			}
		}
		// Read the time after the ladders, so none is newer than the book.
		return BookBuilder.build(pair, clock.instant(), sources);
	}

	record BookView(String pair, Instant asOf, BookState state, List<String> causedBy, TopView topOfBook,
			TopView rawTopOfBook, List<String> staleProviders, List<LevelView> bids, List<LevelView> asks) {

		static BookView of(AggregatedBook book) {
			return new BookView(book.pair().symbol(), book.asOf(), book.state(), book.causedBy(),
					TopView.of(book.topOfBook()), TopView.of(book.rawTopOfBook()), book.staleProviders(),
					book.bids().stream().map(LevelView::of).toList(), book.asks().stream().map(LevelView::of).toList());
		}

	}

	record PairTopView(String pair, Instant asOf, BookState state, List<String> causedBy, LevelView bid,
			LevelView ask, BigDecimal spreadPips, List<String> staleProviders) {

		static PairTopView of(AggregatedBook book) {
			TopOfBook top = book.topOfBook();
			return new PairTopView(book.pair().symbol(), book.asOf(), book.state(), book.causedBy(),
					top.bid().map(LevelView::of).orElse(null), top.ask().map(LevelView::of).orElse(null),
					top.spreadPips().orElse(null), book.staleProviders());
		}

	}

	record TopView(LevelView bid, LevelView ask, BigDecimal spreadPips) {

		static TopView of(TopOfBook top) {
			return new TopView(top.bid().map(LevelView::of).orElse(null), top.ask().map(LevelView::of).orElse(null),
					top.spreadPips().orElse(null));
		}

	}

	record LevelView(String provider, String quoteId, BigDecimal price, BigDecimal amount, LiquidityKind liquidity,
			Instant updatedAt, boolean tradeable) {

		static LevelView of(BookLevel level) {
			return new LevelView(level.providerId(), level.quoteId(), level.price(), level.amount(), level.liquidity(),
					level.updatedAt(), level.tradeable());
		}

	}

}
