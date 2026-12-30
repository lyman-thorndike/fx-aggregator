package com.lymanthorndike.fxaggregator.book;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.lymanthorndike.fxaggregator.pair.CurrencyPair;
import com.lymanthorndike.fxaggregator.provider.Quote;

/**
 * Builds the aggregated book for a pair from every provider's latest ladder.
 *
 * <ul>
 * <li>A provider whose ladder is older than its staleness limit contributes no levels and
 * is listed as stale.</li>
 * <li>Bids are ordered highest first and asks lowest first. Levels at the same price are
 * ordered by provider ID, then smaller amount first, then quote ID, so the order is the
 * same every time.</li>
 * <li>If the best bid is above the best ask, the provider whose prices are further from
 * the other providers' is the outlier. Its levels stay in the book but are marked not
 * tradeable, and the tradeable top of book is taken without it. This repeats until the
 * tradeable top of book is no longer crossed.</li>
 * </ul>
 */
public final class BookBuilder {

	private static final Comparator<BookLevel> TIE_BREAK = Comparator.comparing(BookLevel::providerId)
		.thenComparing(BookLevel::amount)
		.thenComparing(BookLevel::quoteId);

	static final Comparator<BookLevel> BIDS_BEST_FIRST = Comparator
		.comparing(BookLevel::price, Comparator.reverseOrder())
		.thenComparing(TIE_BREAK);

	static final Comparator<BookLevel> ASKS_BEST_FIRST = Comparator.comparing(BookLevel::price)
		.thenComparing(TIE_BREAK);

	private static final BigDecimal TWO = BigDecimal.valueOf(2);

	private BookBuilder() {
	}

	/**
	 * The book for {@code pair} at {@code asOf}.
	 *
	 * @param sources at most one per provider, each with a ladder for {@code pair}
	 */
	public static AggregatedBook build(CurrencyPair pair, Instant asOf, List<BookSource> sources) {
		Set<String> seen = new HashSet<>();
		List<BookSource> fresh = new ArrayList<>();
		List<String> stale = new ArrayList<>();
		for (BookSource source : sources) {
			if (!seen.add(source.providerId())) {
				throw new IllegalArgumentException("More than one ladder from " + source.providerId());
			}
			if (source.ladder().pair() != pair) {
				throw new IllegalArgumentException(
						"Ladder from " + source.providerId() + " is for " + source.ladder().pair().symbol());
			}
			if (isStale(source, asOf)) {
				stale.add(source.providerId());
			}
			else {
				fresh.add(source);
			}
		}

		List<BookLevel> bids = new ArrayList<>();
		List<BookLevel> asks = new ArrayList<>();
		for (BookSource source : fresh) {
			for (Quote quote : source.ladder().levels()) {
				bids.add(level(source, quote, quote.bid()));
				asks.add(level(source, quote, quote.ask()));
			}
		}
		bids.sort(BIDS_BEST_FIRST);
		asks.sort(ASKS_BEST_FIRST);

		Map<String, BigDecimal> mids = fresh.stream()
			.collect(Collectors.toMap(BookSource::providerId, source -> mid(source.ladder().top())));
		Map<String, Instant> updated = fresh.stream()
			.collect(Collectors.toMap(BookSource::providerId, source -> source.ladder().updatedAt()));
		Comparator<String> furthestOut = outlierOrder(mids, updated);

		Set<String> excluded = new LinkedHashSet<>();
		Optional<BookLevel> bestBid = best(bids, excluded);
		Optional<BookLevel> bestAsk = best(asks, excluded);
		while (bestBid.isPresent() && bestAsk.isPresent()
				&& bestBid.get().price().compareTo(bestAsk.get().price()) > 0) {
			excluded.add(moreOutlying(furthestOut, bestBid.get().providerId(), bestAsk.get().providerId()));
			bestBid = best(bids, excluded);
			bestAsk = best(asks, excluded);
		}

		BookState state;
		List<String> causedBy;
		if (!excluded.isEmpty()) {
			state = BookState.CROSSED;
			causedBy = List.copyOf(excluded);
		}
		else if (bestBid.isPresent() && bestAsk.isPresent()
				&& bestBid.get().price().compareTo(bestAsk.get().price()) == 0) {
			state = BookState.LOCKED;
			causedBy = List.of(moreOutlying(furthestOut, bestBid.get().providerId(), bestAsk.get().providerId()));
		}
		else {
			state = BookState.NORMAL;
			causedBy = List.of();
		}

		Function<BookLevel, BookLevel> mark = level -> level.withTradeable(!excluded.contains(level.providerId()));
		List<BookLevel> markedBids = bids.stream().map(mark).toList();
		List<BookLevel> markedAsks = asks.stream().map(mark).toList();
		TopOfBook raw = TopOfBook.of(pair, markedBids.stream().findFirst(), markedAsks.stream().findFirst());
		TopOfBook tradeable = TopOfBook.of(pair, bestBid.map(mark), bestAsk.map(mark));
		return new AggregatedBook(pair, asOf, state, causedBy, tradeable, raw, markedBids, markedAsks, stale);
	}

	/** A ladder is stale once it is older than the provider's staleness limit. */
	static boolean isStale(BookSource source, Instant asOf) {
		Duration age = Duration.between(source.ladder().updatedAt(), asOf);
		return age.compareTo(source.stalenessLimit()) > 0;
	}

	private static BookLevel level(BookSource source, Quote quote, BigDecimal price) {
		return new BookLevel(source.providerId(), quote.quoteId(), price, quote.amount(), source.liquidity(),
				source.ladder().updatedAt(), true);
	}

	private static Optional<BookLevel> best(List<BookLevel> side, Set<String> excluded) {
		return side.stream().filter(level -> !excluded.contains(level.providerId())).findFirst();
	}

	private static BigDecimal mid(Quote quote) {
		return quote.bid().add(quote.ask()).divide(TWO);
	}

	/**
	 * Orders providers from most to least outlying: furthest top-of-book mid from the
	 * median of every fresh provider's mid, then the older quote, then provider ID.
	 */
	private static Comparator<String> outlierOrder(Map<String, BigDecimal> mids, Map<String, Instant> updated) {
		BigDecimal consensus = median(List.copyOf(mids.values()));
		Comparator<String> byDistance = Comparator.comparing(id -> mids.get(id).subtract(consensus).abs());
		Comparator<String> byAge = Comparator.comparing(updated::get);
		return byDistance.reversed().thenComparing(byAge).thenComparing(Comparator.naturalOrder());
	}

	private static String moreOutlying(Comparator<String> furthestOut, String first, String second) {
		return furthestOut.compare(first, second) <= 0 ? first : second;
	}

	private static BigDecimal median(List<BigDecimal> values) {
		if (values.isEmpty()) {
			return BigDecimal.ZERO;
		}
		List<BigDecimal> sorted = values.stream().sorted().toList();
		int middle = sorted.size() / 2;
		return sorted.size() % 2 == 1 ? sorted.get(middle) : sorted.get(middle - 1).add(sorted.get(middle)).divide(TWO);
	}

}
