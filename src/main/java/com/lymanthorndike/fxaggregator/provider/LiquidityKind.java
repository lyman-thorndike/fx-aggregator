package com.lymanthorndike.fxaggregator.provider;

/** How a provider's ladder can be traded. */
public enum LiquidityKind {
	/** Can be taken across several levels and combined with other providers. */
	SWEEPABLE,
	/** Each level is for a single fill of its whole size by this provider. */
	FULL_AMOUNT
}
