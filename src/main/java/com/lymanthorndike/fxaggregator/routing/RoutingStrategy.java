package com.lymanthorndike.fxaggregator.routing;

import java.math.BigDecimal;
import java.util.List;

import com.lymanthorndike.fxaggregator.book.BookLevel;

public interface RoutingStrategy {
	List<BookLevel> candidates(List<BookLevel> levels, Side side, BigDecimal amount);
}
