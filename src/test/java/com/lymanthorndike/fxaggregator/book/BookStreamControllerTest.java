package com.lymanthorndike.fxaggregator.book;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.lymanthorndike.fxaggregator.book.BookConfiguration.StreamProperties;
import com.lymanthorndike.fxaggregator.mock.MockProviders;
import com.lymanthorndike.fxaggregator.provider.ProviderRegistry;

class BookStreamControllerTest {

	private final Clock clock = mock(Clock.class);
	private final ManualScheduler scheduler = new ManualScheduler();
	private MockMvc mvc;
	private BookStreamController controller;

	@BeforeEach
	void setup() {
		when(clock.instant()).thenReturn(Instant.EPOCH);
		mvc = client(new ProviderRegistry(MockProviders.create(clock)));
	}

	private MockMvc client(ProviderRegistry registry) {
		controller = new BookStreamController(new Books(registry, clock), scheduler, new StreamProperties(Duration.ofSeconds(16)));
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
		assertThrows(IllegalArgumentException.class, () -> new StreamProperties(Duration.ofMinutes(16)));
		assertThrows(IllegalArgumentException.class, () -> new StreamProperties(Duration.ZERO));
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
		scheduler.tickLast();
		result.getAsyncResult(2000);
		assertTrue(response.getContentAsString().contains("event:reconnect"));
		assertTrue(scheduler.getQueue().isEmpty());
	}

	@Test
	void shutdownReconnectsAndCompletesActiveRequests() throws Exception {
		var first = connect("EURUSD");
		var second = connect("USDJPY");
		controller.shutdown();
		for (var result : List.of(first, second)) {
			result.getAsyncResult(2000);
			assertTrue(result.getResponse().getContentAsString().contains("event:reconnect"));
		}
		assertTrue(scheduler.getQueue().isEmpty());
	}

	@Test
	void blockedWritesDoNotStarveOtherStreamsOrExpiry() throws Exception {
		var blocked = new CountDownLatch(2);
		var interrupted = new CountDownLatch(2);
		var release = new CountDownLatch(1);
		try (var live = new BookConfiguration().bookScheduler()) {
			var books = new Books(new ProviderRegistry(List.of()), clock);
			var slow = new BookStreamController(books, live, new StreamProperties(Duration.ofSeconds(2))) {
				@Override
				SseEmitter newEmitter() {
					return new SseEmitter(2000L) {
						private boolean initial = true;

						@Override
						public void send(SseEventBuilder event) throws IOException {
							if (initial) {
								initial = false;
								return;
							}
							blocked.countDown();
							try {
								release.await();
							}
							catch (InterruptedException ex) {
								interrupted.countDown();
								throw new IOException(ex);
							}
						}
					};
				}
			};
			slow.stream("EURUSD");
			slow.stream("USDJPY");
			when(clock.instant()).thenReturn(Instant.EPOCH.plusSeconds(2));
			assertTrue(blocked.await(1, TimeUnit.SECONDS));
			var healthy = new BookStreamController(books, live, new StreamProperties(Duration.ofMinutes(15)));
			mvc = MockMvcBuilders.standaloneSetup(healthy).build();
			var result = connect("EURUSD");
			when(clock.instant()).thenReturn(Instant.EPOCH.plusSeconds(17));
			await().atMost(Duration.ofSeconds(1)).until(() -> result.getResponse().getContentAsString().contains("event:heartbeat"));
			assertTrue(interrupted.await(3, TimeUnit.SECONDS));
			healthy.shutdown();
			result.getAsyncResult(2000);
		}
		finally {
			release.countDown();
		}
	}

	@Test
	void lastDisconnectRemovesAllScheduledWork() throws Exception {
		try (var live = new BookConfiguration().bookScheduler()) {
			var books = new Books(new ProviderRegistry(List.of()), clock);
			mvc = MockMvcBuilders.standaloneSetup(new BookStreamController(books, live,
					new StreamProperties(Duration.ofMinutes(15)))).build();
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
			return super.schedule(task, unit.toSeconds(delay) > 1 ? 2 : 1, TimeUnit.DAYS);
		}

		void tick() {
			tickLast();
			await().until(() -> getQueue().size() == 2);
		}

		void tickLast() {
			Runnable task = getQueue().element();
			getQueue().remove(task);
			task.run();
		}

	}

}
