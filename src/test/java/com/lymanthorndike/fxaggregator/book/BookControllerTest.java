package com.lymanthorndike.fxaggregator.book;

import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.lymanthorndike.fxaggregator.provider.ProviderRegistry;

@SpringBootTest
class BookControllerTest {

	private static final Pattern PRICE = Pattern.compile("\"price\":(\\d+\\.\\d+)");

	@Autowired
	private WebApplicationContext context;

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).build();
	}

	@Test
	void showsTheBookForAPair() throws Exception {
		String body = mvc.perform(get("/api/book/EURUSD"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.pair").value("EUR/USD"))
			.andExpect(jsonPath("$.asOf").isString())
			.andExpect(jsonPath("$.state").isString())
			.andExpect(jsonPath("$.causedBy").isArray())
			.andExpect(jsonPath("$.staleProviders").isArray())
			.andExpect(jsonPath("$.topOfBook.bid.price").isNumber())
			.andExpect(jsonPath("$.topOfBook.ask.price").isNumber())
			.andExpect(jsonPath("$.topOfBook.spreadPips").isNumber())
			.andExpect(jsonPath("$.rawTopOfBook.bid.price").isNumber())
			.andExpect(jsonPath("$.bids[0].provider").isString())
			.andExpect(jsonPath("$.bids[0].quoteId").isString())
			.andExpect(jsonPath("$.bids[0].amount").isNumber())
			.andExpect(jsonPath("$.bids[0].liquidity").isString())
			.andExpect(jsonPath("$.bids[0].tradeable").isBoolean())
			.andExpect(jsonPath("$.asks[0].price").isNumber())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertPricesHaveDecimals(body, 5);
		assertLooksReal(body);
	}

	@Test
	void jpyPricesHaveThreeDecimals() throws Exception {
		String body = mvc.perform(get("/api/book/USD-JPY"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.pair").value("USD/JPY"))
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertPricesHaveDecimals(body, 3);
	}

	@Test
	void includesNullSpreadWhenNoProviderQuotes() throws Exception {
		var clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
		var books = new Books(new ProviderRegistry(List.of()), clock);
		var controller = new BookController(books, new BookConfiguration().spreadHistory(books));
		MockMvcBuilders.standaloneSetup(controller).build().perform(get("/api/book/EURUSD/spread-history"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].spreadPips").hasJsonPath())
			.andExpect(jsonPath("$[0].spreadPips").value(nullValue()));
	}

	@Test
	void showsSpreadHistoryForKnownPairsOnly() throws Exception {
		mvc.perform(get("/api/book/USD-JPY/spread-history"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].timestamp").isString())
			.andExpect(jsonPath("$[0].spreadPips").isNumber());
		mvc.perform(get("/api/book/UNKNOWN/spread-history")).andExpect(status().isNotFound());
	}

	@Test
	void showsTheTopOfBookForEveryPair() throws Exception {
		String body = mvc.perform(get("/api/book"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(8))
			.andExpect(jsonPath("$[0].pair").value("EUR/USD"))
			.andExpect(jsonPath("$[0].state").isString())
			.andExpect(jsonPath("$[0].bid.price").isNumber())
			.andExpect(jsonPath("$[0].ask.price").isNumber())
			.andExpect(jsonPath("$[0].spreadPips").isNumber())
			.andExpect(jsonPath("$[0].spreadSample.timestamp").isString())
			.andExpect(jsonPath("$[7].pair").value("EUR/JPY"))
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertLooksReal(body);
	}

	@Test
	void unknownPairIsNotFound() throws Exception {
		mvc.perform(get("/api/book/EURXYZ")).andExpect(status().isNotFound());
	}

	private static void assertPricesHaveDecimals(String body, int decimals) {
		Matcher matcher = PRICE.matcher(body);
		int found = 0;
		while (matcher.find()) {
			String price = matcher.group(1);
			assertTrue(price.length() - price.indexOf('.') - 1 == decimals, "price " + price + " in " + body);
			found++;
		}
		assertTrue(found > 0, "no prices in " + body);
	}

	private static void assertLooksReal(String body) {
		String lower = body.toLowerCase(Locale.ROOT);
		for (String word : new String[] { "mock", "simulat", "demo", "test" }) {
			assertFalse(lower.contains(word), "response mentions " + word + ": " + body);
		}
	}

}
