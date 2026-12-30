package com.lymanthorndike.fxaggregator.provider;

/** Whether a provider's prices are firm or subject to last look. */
public enum ExecutionStyle {
	/** The provider fills at the price shown, with no hold. */
	FIRM,
	/** The provider may hold an order and then accept or reject it. */
	LAST_LOOK
}
