package com.lymanthorndike.fxaggregator.routing;

import java.math.BigDecimal;
import java.util.List;

import com.lymanthorndike.fxaggregator.book.AggregatedBook;
import com.lymanthorndike.fxaggregator.book.BookLevel;

public interface RoutingStrategy {
	List<BookLevel> candidates(AggregatedBook book, Side side, BigDecimal amount);
}
