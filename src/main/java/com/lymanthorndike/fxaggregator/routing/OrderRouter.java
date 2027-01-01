package com.lymanthorndike.fxaggregator.routing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.function.Supplier;

import com.lymanthorndike.fxaggregator.book.AggregatedBook;
import com.lymanthorndike.fxaggregator.book.BookLevel;
import com.lymanthorndike.fxaggregator.client.Client;
import com.lymanthorndike.fxaggregator.provider.LiquidityKind;
import com.lymanthorndike.fxaggregator.routing.Order.Attempt;
import com.lymanthorndike.fxaggregator.routing.Order.Reason;
import com.lymanthorndike.fxaggregator.routing.Order.Status;
import com.lymanthorndike.fxaggregator.routing.Order.TimeInForce;

record OrderRouter(RoutingStrategy strategy, Execution execution) {
	private static final int MAX_ATTEMPTS = 50;
	private static final int MAX_CONSECUTIVE_REJECTS = 36;

	private record QuoteKey(String provider, String quote) {}

	interface Execution {
		Decision request(BookLevel level, Side side, BigDecimal amount) throws InterruptedException;
	}

	record Decision(long holdMillis, boolean accepted, Instant decidedAt) {}

	Order route(String id, Supplier<AggregatedBook> snapshots, Side side, BigDecimal amount, Client client) throws InterruptedException {
		return route(id, snapshots.get(), snapshots, side, amount, client, null, null);
	}

	Order route(String id, AggregatedBook book, Supplier<AggregatedBook> snapshots, Side side, BigDecimal amount,
			Client client, BigDecimal limitPrice, TimeInForce timeInForce) throws InterruptedException {
		var current = book;
		var remaining = new HashMap<QuoteKey, BigDecimal>();
		var attempts = new ArrayList<Attempt>();
		BigDecimal left = amount;
		BigDecimal total = BigDecimal.ZERO;
		BigDecimal retry = BigDecimal.ZERO;
		BigDecimal original = null;
		int consecutiveRejects = 0;
		boolean limitReached = false;
		while (left.signum() > 0) {
			if (attempts.size() >= MAX_ATTEMPTS || consecutiveRejects >= MAX_CONSECUTIVE_REJECTS) {
				limitReached = true;
				break;
			}
			if (!attempts.isEmpty()) {
				current = snapshots.get();
			}
			var levels = side == Side.BUY ? current.asks() : current.bids();
			var available = new ArrayList<BookLevel>();
			for (var level : levels) {
				if (limitPrice != null && side.cost(limitPrice, level.price()).signum() > 0) {
					continue;
				}
				if (level.liquidity() == LiquidityKind.FULL_AMOUNT && left.compareTo(amount) != 0) {
					continue;
				}
				var key = new QuoteKey(level.providerId(), level.quoteId());
				var size = remaining.getOrDefault(key, level.amount());
				if (size.signum() > 0) {
					available.add(new BookLevel(level.providerId(), level.quoteId(), level.price(), size,
							level.liquidity(), level.updatedAt(), level.tradeable()));
				}
			}
			var candidates = strategy.candidates(available, side, left);
			if (candidates.isEmpty() || timeInForce == TimeInForce.FOK && !canFill(candidates, left)) {
				break;
			}
			var level = candidates.getFirst();
			if (retry.signum() == 0) {
				original = level.price();
				retry = left.min(level.amount());
			} else if (level.liquidity() == LiquidityKind.FULL_AMOUNT) {
				retry = amount;
			}
			var take = retry.min(level.amount());
			var decision = execution.request(level, side, take);
			boolean filled = decision.accepted();
			consecutiveRejects = filled ? 0 : consecutiveRejects + 1;
			attempts.add(new Attempt(level.providerId(), level.quoteId(), take, level.price(), decision.holdMillis(),
					filled, filled ? level.price() : null, original, filled ? side.cost(original, level.price()) : null,
					decision.decidedAt()));
			remaining.put(new QuoteKey(level.providerId(), level.quoteId()),
					filled ? level.amount().subtract(take) : BigDecimal.ZERO);
			if (filled) {
				total = total.add(take.multiply(level.price()));
				left = left.subtract(take);
				retry = retry.subtract(take);
			}
		}
		if (timeInForce == TimeInForce.FOK && left.signum() > 0) {
			left = amount;
			attempts.replaceAll(attempt -> new Attempt(attempt.provider(), attempt.quoteId(), attempt.amount(),
					attempt.shownPrice(), attempt.holdMillis(), attempt.accepted(), null, attempt.originalPrice(), null,
					attempt.decidedAt()));
		}
		var filled = amount.subtract(left);
		var empty = limitPrice == null ? Status.REJECTED : Status.CANCELLED;
		var status = filled.signum() == 0 ? empty : left.signum() == 0 ? Status.FILLED : Status.PARTIALLY_FILLED;
		Reason reason = null;
		if (limitPrice != null && left.signum() > 0) {
			reason = limitReached ? Reason.ROUTING_LIMIT : consecutiveRejects > 0
					? Reason.LAST_LOOK_REJECT : Reason.INSUFFICIENT_LIQUIDITY;
		}
		var vwap = filled.signum() == 0 ? null : total.divide(filled, book.pair().scale(), RoundingMode.HALF_EVEN);
		return new Order(id, book.asOf(), book.pair().symbol(), side, amount, client, status, filled, vwap,
				List.copyOf(attempts), limitReached, limitPrice, timeInForce, limitPrice == null ? BigDecimal.ZERO : left, reason);
	}

	private static boolean canFill(List<BookLevel> candidates, BigDecimal left) {
		var sweep = BigDecimal.ZERO;
		for (var level : candidates) {
			if (level.liquidity() == LiquidityKind.FULL_AMOUNT) {
				if (level.amount().compareTo(left) >= 0) return true;
			} else {
				sweep = sweep.add(level.amount());
			}
		}
		return sweep.compareTo(left) >= 0;
	}
}
