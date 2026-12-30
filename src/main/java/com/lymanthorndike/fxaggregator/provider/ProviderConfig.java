package com.lymanthorndike.fxaggregator.provider;

import java.time.Duration;
import java.util.Objects;

/**
 * How a liquidity provider trades.
 *
 * @param type the kind of firm
 * @param execution firm or last look
 * @param typicalHoldTime how long the provider usually holds an order under last look;
 *        zero for a firm provider
 * @param stalenessLimit how long a quote may go without an update before it is stale
 * @param liquidity sweepable or full amount
 */
public record ProviderConfig(
		ProviderType type,
		ExecutionStyle execution,
		Duration typicalHoldTime,
		Duration stalenessLimit,
		LiquidityKind liquidity) {

	public ProviderConfig {
		Objects.requireNonNull(type, "type");
		Objects.requireNonNull(execution, "execution");
		Objects.requireNonNull(typicalHoldTime, "typicalHoldTime");
		Objects.requireNonNull(stalenessLimit, "stalenessLimit");
		Objects.requireNonNull(liquidity, "liquidity");
		if (typicalHoldTime.isNegative()) {
			throw new IllegalArgumentException("typicalHoldTime must not be negative");
		}
		if (!stalenessLimit.isPositive()) {
			throw new IllegalArgumentException("stalenessLimit must be positive");
		}
	}

}
