package com.lymanthorndike.fxaggregator.book;

/** Whether the raw best bid and best ask across providers are in the right order. */
public enum BookState {
	/** The best bid is below the best ask. */
	NORMAL,
	/** The best bid equals the best ask. */
	LOCKED,
	/**
	 * The best bid was above the best ask. The provider or providers that caused it are held
	 * out of the tradeable book.
	 */
	CROSSED
}
