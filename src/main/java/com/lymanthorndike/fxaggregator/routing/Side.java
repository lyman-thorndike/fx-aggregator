package com.lymanthorndike.fxaggregator.routing;

import java.math.BigDecimal;

public enum Side {
	BUY, SELL;

	public BigDecimal cost(BigDecimal original, BigDecimal current) {
		return this == BUY ? current.subtract(original) : original.subtract(current);
	}
}
