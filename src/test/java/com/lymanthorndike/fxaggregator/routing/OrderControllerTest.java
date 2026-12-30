package com.lymanthorndike.fxaggregator.routing;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import com.jayway.jsonpath.JsonPath;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.lymanthorndike.fxaggregator.book.Books;
import com.lymanthorndike.fxaggregator.client.Client;
import com.lymanthorndike.fxaggregator.client.Clients;
import com.lymanthorndike.fxaggregator.mock.MockProviders;
import com.lymanthorndike.fxaggregator.provider.ProviderRegistry;
import com.lymanthorndike.fxaggregator.provider.LiquidityProvider;
import com.lymanthorndike.fxaggregator.scorecard.Scorecards;

class OrderControllerTest {
	private final Clients clients = new Clients(List.of(new Client("FXA-CLI-000001", "Corvane Partners", "hedge fund", 1)));

	private OrderController controller() {
		var clock = Clock.fixed(Instant.parse("2026-03-10T13:00:00Z"), ZoneOffset.UTC);
		var providers = new ProviderRegistry(MockProviders.create(clock));
		var books = new Books(providers, clock);
		return new OrderController(books, providers, clock, clients, scorecards(books));
	}

	private Scorecards scorecards(Books books) {
		return new Scorecards(books.registry().all().stream().map(LiquidityProvider::id).toList(), books.clock(), books::snapshot);
	}

	private MockMvc service() {
		return MockMvcBuilders.standaloneSetup(controller()).build();
	}

	@Test
	void refusesExcessRoutesWithoutQueuingAndReleasesSlots() throws Exception {
		var clock = Clock.fixed(Instant.parse("2026-03-10T13:00:00Z"), ZoneOffset.UTC);
		var providers = new ProviderRegistry(MockProviders.create(clock));
		var books = new Books(providers, clock);
		var occupied = new CountDownLatch(8);
		var release = new CountDownLatch(1);
		var blocked = org.mockito.Mockito.mock(Books.class);
		org.mockito.Mockito.when(blocked.snapshot(org.mockito.ArgumentMatchers.any())).thenAnswer(call -> {
			occupied.countDown();
			if (!release.await(10, TimeUnit.SECONDS)) {
				throw new AssertionError("Route did not resume");
			}
			return books.snapshot(call.getArgument(0));
		});
		var controller = new OrderController(blocked, providers, clock, clients, scorecards(books));
		var mvc = MockMvcBuilders.standaloneSetup(controller).build();
		var ticket = new OrderController.Ticket("EUR/USD", "BUY", BigDecimal.ONE, "FXA-CLI-000001");
		try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
			try {
				for (int index = 0; index < 8; index++) {
					pool.submit(() -> controller.submit(ticket));
				}
				org.junit.jupiter.api.Assertions.assertTrue(occupied.await(5, TimeUnit.SECONDS));
				mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
					{"pair":"EUR/USD","side":"BUY","amount":1,"clientId":"FXA-CLI-000001"}
					""")).andExpect(status().isServiceUnavailable());
			} finally {
				release.countDown();
			}
		}
		org.junit.jupiter.api.Assertions.assertEquals(8, controller.history().size());
		controller.submit(ticket);
		org.junit.jupiter.api.Assertions.assertEquals(9, controller.history().size());
	}

	@Test
	void evictsOldestCompletionAndContinuesAcceptingOrders() throws Exception {
		var controller = controller();
		var ticket = new OrderController.Ticket("EUR/USD", "BUY", BigDecimal.ONE, "FXA-CLI-000001");
		var first = controller.submit(ticket);
		for (int index = 1; index < OrderController.HISTORY_LIMIT; index++) {
			controller.remember(new Order("FXA-ORD-" + index, first.submittedAt(), first.pair(), first.side(),
					first.amount(), first.client(), first.status(), first.filledAmount(), first.vwap(), first.attempts(), false));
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
				{"pair":"EUR/USD","side":"buy","amount":"1000000.000","clientId":"FXA-CLI-000001"}
				"""))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.id").isString())
			.andExpect(jsonPath("$.status").value("FILLED"))
			.andExpect(jsonPath("$.routingLimitReached").value(false))
			.andExpect(jsonPath("$.attempts[0].provider").isString()).andReturn().getResponse();
		String id = JsonPath.read(response.getContentAsString(), "$.id");
		mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
				{"pair":"USDJPY","side":"SELL","amount":"500000","clientId":"FXA-CLI-000001"}
				"""))
			.andExpect(status().isCreated());
		mvc.perform(get("/api/orders"))
			.andExpect(jsonPath("$[0].pair").value("USD/JPY"))
			.andExpect(jsonPath("$[1].id").value(id));
		mvc.perform(get("/api/orders/" + id))
			.andExpect(jsonPath("$.client.id").value("FXA-CLI-000001"))
			.andExpect(jsonPath("$.client.name").value("Corvane Partners"));
		var restarted = service();
		restarted.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
				{"pair":"USDJPY","side":"SELL","amount":500000,"clientId":"FXA-CLI-000001"}
				""")).andExpect(status().isCreated());
		restarted.perform(get("/api/orders/" + id)).andExpect(status().isNotFound());
	}

	@Test
	void missingAndUnknownClientsLeaveNoOrder() throws Exception {
		var mvc = service();
		for (String field : List.of("", ",\"clientId\":\" \"", ",\"client\":\"Corvane Partners\"")) {
			mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
					{"pair":"EUR/USD","side":"BUY","amount":1%s}
					""".formatted(field)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.detail").value("Client ID is required."));
		}
		mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("""
				{"pair":"EUR/USD","side":"BUY","amount":1,"clientId":"FXA-CLI-999999"}
				"""))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.detail").value("Unknown client ID: FXA-CLI-999999"));
		mvc.perform(get("/api/orders")).andExpect(jsonPath("$").isEmpty());
	}

	@Test
	void invalidTicketsLeaveNoOrder() throws Exception {
		var mvc = service();
		for (String request : new String[] { "{}", """
				{"pair":"EUR/USD","side":"BUY","amount":0,"clientId":"FXA-CLI-000001"}
				""", """
				{"pair":"EUR/USD","side":"BUY","amount":1.001,"clientId":"FXA-CLI-000001"}
				""", """
				{"pair":"EUR/USD","side":"BID","clientId":"FXA-CLI-000001","amount":10}
				""", """
				{"pair":"EUR/USD","side":"BUY","clientId":"FXA-CLI-000001","amount":1,"timeInForce":"FOK"}
				""", """
				{"pair":"EUR/USD","side":"BUY","clientId":"FXA-CLI-000001","amount":1,"timeInForce":"IOC"}
				""", """
				{"pair":"EUR/USD","side":"BUY","clientId":"FXA-CLI-000001","amount":1,"timeInForce":"UNKNOWN"}
				""" }) {
			mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(request))
				.andExpect(status().isBadRequest());
		}
		mvc.perform(get("/api/orders")).andExpect(jsonPath("$").isEmpty());
	}
}
