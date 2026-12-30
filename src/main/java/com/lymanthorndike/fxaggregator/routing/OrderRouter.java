package com.lymanthorndike.fxaggregator.routing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

import com.lymanthorndike.fxaggregator.book.AggregatedBook;
import com.lymanthorndike.fxaggregator.book.BookLevel;
import com.lymanthorndike.fxaggregator.provider.LiquidityKind;
import com.lymanthorndike.fxaggregator.routing.Order.Attempt;
import com.lymanthorndike.fxaggregator.routing.Order.Status;

record OrderRouter(RoutingStrategy strategy, Execution execution) {

	interface Execution {
		Decision request(BookLevel level, Side side, BigDecimal amount) throws InterruptedException;
	}

	record Decision(long holdMillis, boolean accepted) {}

	Order route(String id, AggregatedBook book, Side side, BigDecimal amount, String client) throws InterruptedException {
		var attempts = new ArrayList<Attempt>();
		BigDecimal left = amount;
		BigDecimal total = BigDecimal.ZERO;
		BigDecimal retry = BigDecimal.ZERO;
		BigDecimal original = null;
		for (var level : strategy.candidates(book, side, amount)) {
			if (level.liquidity() == LiquidityKind.FULL_AMOUNT) {
				if (left.compareTo(amount) != 0 || level.amount().compareTo(amount) < 0) {
					continue;
				}
				if (retry.signum() > 0) {
					retry = amount;
				}
			}
			var available = level.amount().min(left);
			while (available.signum() > 0) {
				var take = retry.signum() > 0 ? retry.min(available) : available;
				if (retry.signum() == 0) {
					original = level.price();
					retry = take;
				}
				var decision = execution.request(level, side, take);
				boolean filled = decision.accepted();
				attempts.add(new Attempt(level.providerId(), level.quoteId(), take, level.price(), decision.holdMillis(),
						filled, filled ? level.price() : null, original, filled ? side.cost(original, level.price()) : null));
				if (!filled) {
					break;
				}
				total = total.add(take.multiply(level.price()));
				left = left.subtract(take);
				available = available.subtract(take);
				retry = retry.subtract(take);
			}
			if (left.signum() == 0) {
				break;
			}
		}
		var filled = amount.subtract(left);
		var status = filled.signum() == 0 ? Status.REJECTED : left.signum() == 0 ? Status.FILLED : Status.PARTIALLY_FILLED;
		var vwap = filled.signum() == 0 ? null : total.divide(filled, book.pair().scale(), RoundingMode.HALF_EVEN);
		return new Order(id, book.asOf(), book.pair().symbol(), side, amount, client, status, filled, vwap,
				List.copyOf(attempts));
	}
}
