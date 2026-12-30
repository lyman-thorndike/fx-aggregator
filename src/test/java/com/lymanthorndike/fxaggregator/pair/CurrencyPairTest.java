package com.lymanthorndike.fxaggregator.pair;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

class CurrencyPairTest {

	@Test
	void jpyPairsQuoteToThreePlacesAndOthersToFive() {
		assertEquals(3, CurrencyPair.USD_JPY.scale());
		assertEquals(3, CurrencyPair.EUR_JPY.scale());
		assertEquals(5, CurrencyPair.EUR_USD.scale());
		assertEquals(5, CurrencyPair.EUR_GBP.scale());
	}

	@Test
	void findsAPairByCodeOrSymbol() {
		assertEquals(Optional.of(CurrencyPair.EUR_USD), CurrencyPair.fromCode("EURUSD"));
		assertEquals(Optional.of(CurrencyPair.EUR_USD), CurrencyPair.fromCode("eur-usd"));
		assertEquals(Optional.of(CurrencyPair.USD_JPY), CurrencyPair.fromCode("USD/JPY"));
		assertEquals(Optional.empty(), CurrencyPair.fromCode("EURXYZ"));
		assertEquals(Optional.empty(), CurrencyPair.fromCode(null));
	}

	@Test
	void crossesAreThePairsWithoutUsd() {
		assertTrue(CurrencyPair.EUR_GBP.isCross());
		assertTrue(CurrencyPair.EUR_JPY.isCross());
		assertFalse(CurrencyPair.GBP_USD.isCross());
		assertEquals("EUR/GBP", CurrencyPair.EUR_GBP.symbol());
	}

}
