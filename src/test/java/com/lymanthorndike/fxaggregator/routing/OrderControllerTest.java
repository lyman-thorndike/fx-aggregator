package com.lymanthorndike.fxaggregator.routing;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.lymanthorndike.fxaggregator.book.Books;
import com.lymanthorndike.fxaggregator.mock.MockProviders;
import com.lymanthorndike.fxaggregator.provider.ProviderRegistry;

class OrderControllerTest {
	private MockMvc service() {
		var clock = Clock.fixed(Instant.parse("2026-03-10T13:00:00Z"), ZoneOffset.UTC);
		var providers = new ProviderRegistry(MockProviders.create(clock));
		return MockMvcBuilders.standaloneSetup(new OrderController(new Books(providers, clock), providers, clock)).build();
	}

	@Test
	void keepsCompletedOrdersNewestFirstUntilRestart() throws Exception {
		var mvc = service();
		mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
				{"pair":"EUR/USD","side":"buy","amount":1000000,"client":"Alder"}
				"""))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.id").value("FXA-ORD-000001"))
			.andExpect(jsonPath("$.status").value("FILLED"))
			.andExpect(jsonPath("$.attempts[0].provider").isString());
		mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
				{"pair":"USDJPY","side":"SELL","amount":"500000"}
				"""))
			.andExpect(status().isCreated());
		mvc.perform(get("/api/orders"))
			.andExpect(jsonPath("$[0].id").value("FXA-ORD-000002"))
			.andExpect(jsonPath("$[1].id").value("FXA-ORD-000001"));
		mvc.perform(get("/api/orders/FXA-ORD-000001")).andExpect(jsonPath("$.client").value("Alder"));
		service().perform(get("/api/orders/FXA-ORD-000001")).andExpect(status().isNotFound());
	}

	@Test
	void invalidTicketsLeaveNoOrder() throws Exception {
		var mvc = service();
		for (String request : new String[] { "{}", """
				{"pair":"EUR/USD","side":"BUY","amount":0}
				""", """
				{"pair":"EUR/USD","side":"BID","amount":10}
				""" }) {
			mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(request))
				.andExpect(status().isBadRequest());
		}
		mvc.perform(get("/api/orders")).andExpect(jsonPath("$").isEmpty());
	}
}
