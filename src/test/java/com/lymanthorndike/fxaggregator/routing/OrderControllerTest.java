package com.lymanthorndike.fxaggregator.routing;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import com.jayway.jsonpath.JsonPath;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.lymanthorndike.fxaggregator.book.Books;
import com.lymanthorndike.fxaggregator.mock.MockProviders;
import com.lymanthorndike.fxaggregator.provider.ProviderRegistry;

class OrderControllerTest {
	private OrderController controller() {
		var clock = Clock.fixed(Instant.parse("2026-03-10T13:00:00Z"), ZoneOffset.UTC);
		var providers = new ProviderRegistry(MockProviders.create(clock));
		return new OrderController(new Books(providers, clock), providers, clock);
	}

	private MockMvc service() {
		return MockMvcBuilders.standaloneSetup(controller()).build();
	}

	@Test
	void evictsOldestCompletionAndContinuesAcceptingOrders() throws Exception {
		var controller = controller();
		var ticket = new OrderController.Ticket("EUR/USD", "BUY", BigDecimal.ONE, null);
		var first = controller.submit(ticket);
		for (int index = 1; index < OrderController.HISTORY_LIMIT; index++) {
			controller.remember(new Order("FXA-ORD-" + index, first.submittedAt(), first.pair(), first.side(),
					first.amount(), null, first.status(), first.filledAmount(), first.vwap(), first.attempts(), false));
		}
		var newest = controller.submit(ticket);
		org.junit.jupiter.api.Assertions.assertEquals(OrderController.HISTORY_LIMIT, controller.history().size());
		org.junit.jupiter.api.Assertions.assertEquals(newest, controller.history().getFirst());
		MockMvcBuilders.standaloneSetup(controller).build().perform(get("/api/orders/" + first.id()))
			.andExpect(status().isNotFound());
	}

	@Test
	void keepsCompletedOrdersNewestFirstUntilRestart() throws Exception {
		var mvc = service();
		var response = mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
				{"pair":"EUR/USD","side":"buy","amount":"1000000.000","client":"Alder"}
				"""))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.id").isString())
			.andExpect(jsonPath("$.status").value("FILLED"))
			.andExpect(jsonPath("$.routingLimitReached").value(false))
			.andExpect(jsonPath("$.attempts[0].provider").isString()).andReturn().getResponse();
		String id = JsonPath.read(response.getContentAsString(), "$.id");
		mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
				{"pair":"USDJPY","side":"SELL","amount":"500000"}
				"""))
			.andExpect(status().isCreated());
		mvc.perform(get("/api/orders"))
			.andExpect(jsonPath("$[0].pair").value("USD/JPY"))
			.andExpect(jsonPath("$[1].id").value(id));
		mvc.perform(get("/api/orders/" + id)).andExpect(jsonPath("$.client").value("Alder"));
		var restarted = service();
		restarted.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
				{"pair":"USDJPY","side":"SELL","amount":500000}
				""")).andExpect(status().isCreated());
		restarted.perform(get("/api/orders/" + id)).andExpect(status().isNotFound());
	}

	@Test
	void invalidTicketsLeaveNoOrder() throws Exception {
		var mvc = service();
		for (String request : new String[] { "{}", """
				{"pair":"EUR/USD","side":"BUY","amount":0}
				""", """
				{"pair":"EUR/USD","side":"BUY","amount":1.001}
				""", """
				{"pair":"EUR/USD","side":"BID","amount":10}
				""" }) {
			mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(request))
				.andExpect(status().isBadRequest());
		}
		mvc.perform(get("/api/orders")).andExpect(jsonPath("$").isEmpty());
	}
}
