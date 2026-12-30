package com.lymanthorndike.fxaggregator.book;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.lymanthorndike.fxaggregator.mock.MockProviders;
import com.lymanthorndike.fxaggregator.provider.ProviderRegistry;

class BookStreamControllerTest {

	private final Clock clock = mock(Clock.class);
	private final ManualScheduler scheduler = new ManualScheduler();
	private MockMvc mvc;

	@BeforeEach
	void setup() {
		when(clock.instant()).thenReturn(Instant.EPOCH);
		mvc = client(new ProviderRegistry(MockProviders.create(clock)));
	}

	private MockMvc client(ProviderRegistry registry) {
		var controller = new BookStreamController(new Books(registry, clock), scheduler, Duration.ofSeconds(16));
		return MockMvcBuilders.standaloneSetup(controller).build();
	}

	@AfterEach
	void shutdown() {
		scheduler.shutdownNow();
	}

	@Test
	void rejectsInvalidRequestsBeforeScheduling() throws Exception {
		for (String pairs : List.of("", "EURUSD,", "EURUSD,UNKNOWN")) {
			mvc.perform(get("/api/stream/book").param("pairs", pairs)).andExpect(status().isBadRequest());
		}
		assertTrue(scheduler.getQueue().isEmpty());
		assertThrows(IllegalArgumentException.class, () -> new BookStreamController(
				new Books(new ProviderRegistry(List.of()), clock), scheduler, Duration.ofMinutes(16)));
	}

	@Test
	void sendsOnlyDistinctRequestedTopsAndLimitsTheUpdateRate() throws Exception {
		var response = connect("EURUSD,USDJPY,eurusd").getResponse();
		String body = response.getContentAsString();
		assertEquals(2, body.lines().filter("event:book"::equals).count());
		for (String field : List.of("EUR/USD", "USD/JPY", "asOf", "state", "bid", "ask", "provider", "price", "spreadPips")) {
			assertTrue(body.contains("\"" + field + "\""), body);
		}
		assertFalse(body.contains("\"bids\""));
		assertEquals(Duration.ofMillis(200), scheduler.delay);
		scheduler.tick();
		assertEquals(body, response.getContentAsString());
		when(clock.instant()).thenReturn(Instant.EPOCH.plusSeconds(3));
		scheduler.tick();
		assertTrue(response.getContentAsString().length() > body.length());
		assertEquals(Duration.ofMillis(200), scheduler.delay);
	}

	@Test
	void quietBookSendsHeartbeatThenReconnectsAndStops() throws Exception {
		mvc = client(new ProviderRegistry(List.of()));
		var result = connect("EURUSD");
		var response = result.getResponse();
		String initial = response.getContentAsString();
		when(clock.instant()).thenReturn(Instant.EPOCH.plusSeconds(14));
		scheduler.tick();
		assertEquals(initial, response.getContentAsString());
		when(clock.instant()).thenReturn(Instant.EPOCH.plusSeconds(15));
		scheduler.tick();
		assertTrue(response.getContentAsString().startsWith(initial + "event:heartbeat"));
		when(clock.instant()).thenReturn(Instant.EPOCH.plusSeconds(16));
		scheduler.tick();
		assertTrue(response.getContentAsString().contains("event:reconnect"));
		result.getAsyncResult(0);
		assertTrue(scheduler.getQueue().isEmpty());
	}

	@Test
	void lastDisconnectRemovesAllScheduledWork() throws Exception {
		try (var live = new BookConfiguration().bookScheduler()) {
			var books = new Books(new ProviderRegistry(List.of()), clock);
			mvc = MockMvcBuilders.standaloneSetup(new BookStreamController(books, live, Duration.ofMinutes(15))).build();
			var first = connect("EURUSD");
			var second = connect("USDJPY");
			first.getRequest().getAsyncContext().complete();
			assertTrue(live.getTaskCount() > 0);
			second.getRequest().getAsyncContext().complete();
			assertTrue(live.getQueue().isEmpty());
		}
	}

	private MvcResult connect(String pairs) throws Exception {
		return mvc.perform(get("/api/stream/book").param("pairs", pairs))
			.andExpect(request().asyncStarted()).andReturn();
	}

	private static class ManualScheduler extends ScheduledThreadPoolExecutor {

		private Duration delay;

		ManualScheduler() {
			super(1);
			setRemoveOnCancelPolicy(true);
		}

		@Override
		public ScheduledFuture<?> schedule(Runnable task, long delay, TimeUnit unit) {
			this.delay = Duration.ofNanos(unit.toNanos(delay));
			return super.schedule(task, 1, TimeUnit.DAYS);
		}

		void tick() {
			Runnable task = getQueue().element();
			getQueue().remove(task);
			task.run();
		}

	}

}
