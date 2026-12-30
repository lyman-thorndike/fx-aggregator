package com.lymanthorndike.fxaggregator.routing;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import com.lymanthorndike.fxaggregator.book.AggregatedBook;
import com.lymanthorndike.fxaggregator.book.BookLevel;
import com.lymanthorndike.fxaggregator.provider.LiquidityKind;

public final class BestPrice implements RoutingStrategy {

	@Override
	public List<BookLevel> candidates(AggregatedBook book, Side side, BigDecimal amount) {
		var levels = side == Side.BUY ? book.asks() : book.bids();
		var candidates = new ArrayList<BookLevel>();
		BookLevel bestFull = null;
		BigDecimal left = amount;
		BigDecimal total = BigDecimal.ZERO;
		for (var level : levels) {
			if (!level.tradeable()) {
				continue;
			}
			if (level.liquidity() == LiquidityKind.FULL_AMOUNT) {
				if (level.amount().compareTo(amount) >= 0) {
					candidates.add(level);
					if (bestFull == null) {
						bestFull = level;
					}
				}
				continue;
			}
			candidates.add(level);
			var take = left.min(level.amount());
			total = total.add(level.price().multiply(take));
			left = left.subtract(take);
		}
		if (bestFull != null && (left.signum() > 0 || side.cost(total, bestFull.price().multiply(amount)).signum() < 0)) {
			candidates.remove(bestFull);
			candidates.addFirst(bestFull);
		}
		return candidates;
	}
}
