package com.lymanthorndike.fxaggregator.book;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.lymanthorndike.fxaggregator.pair.CurrencyPair;

@RestController
@RegisterReflectionForBinding(BookStreamController.Update.class)
class BookStreamController {

	private final Books books;
	private final ScheduledExecutorService scheduler;
	private final Duration lifetime;
	private final Set<Subscription> active = ConcurrentHashMap.newKeySet();
	private volatile boolean closing;

	BookStreamController(Books books, ScheduledExecutorService scheduler, BookConfiguration.StreamProperties properties) {
		this.books = books;
		this.scheduler = scheduler;
		this.lifetime = properties.lifetime();
	}

	@EventListener(ContextClosedEvent.class)
	void shutdown() {
		closing = true;
		active.forEach(Subscription::drain);
	}

	@GetMapping(value = "/api/stream/book", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	SseEmitter stream(@RequestParam String pairs) {
		Set<CurrencyPair> requested = new LinkedHashSet<>();
		for (String code : pairs.split(",", -1)) {
			requested.add(CurrencyPair.fromCode(code)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown currency pair")));
		}
		return new Subscription(requested).start();
	}

	SseEmitter newEmitter() {
		return new SseEmitter(lifetime.toMillis());
	}

	private final class Subscription implements Runnable {

		private final Set<CurrencyPair> requested;
		private final EnumMap<CurrencyPair, Top> previous = new EnumMap<>(CurrencyPair.class);
		private final SseEmitter emitter = newEmitter();
		private final Instant opened = books.clock().instant();
		private final Instant reconnectAt = opened.plus(lifetime).minusMillis(Math.min(200, lifetime.toMillis() / 10));
		private Instant heartbeat = opened.plusSeconds(15);
		private ScheduledFuture<?> pending;
		private ScheduledFuture<?> expiry;
		private Thread writer;
		private boolean closed;

		Subscription(Set<CurrencyPair> requested) {
			this.requested = requested;
		}

		SseEmitter start() {
			emitter.onCompletion(this::stop);
			emitter.onTimeout(this::stop);
			emitter.onError(error -> stop());
			synchronized (this) {
				active.add(this);
				expiry = scheduler.schedule(this::expire, lifetime.toMillis(), TimeUnit.MILLISECONDS);
				writer = Thread.currentThread();
			}
			run();
			return emitter;
		}

		private synchronized void dispatch() {
			if (!closed && writer == null) {
				writer = Thread.ofVirtual().unstarted(this);
				writer.start();
			}
		}

		private synchronized void drain() {
			if (closed) {
				return;
			}
			if (pending != null) {
				pending.cancel(false);
			}
			if (expiry.getDelay(TimeUnit.SECONDS) >= 1) {
				expiry.cancel(false);
				expiry = scheduler.schedule(this::expire, 1, TimeUnit.SECONDS);
			}
			dispatch();
		}

		private void expire() {
			stop();
			Thread.startVirtualThread(emitter::complete);
		}

		private synchronized void stop() {
			if (closed) {
				return;
			}
			closed = true;
			active.remove(this);
			expiry.cancel(false);
			if (writer != null && writer != Thread.currentThread()) {
				writer.interrupt();
			}
			if (pending != null) {
				pending.cancel(false);
			}
		}

		@Override
		public void run() {
			try {
				Instant now = books.clock().instant();
				if (closing || !now.isBefore(reconnectAt)) {
					emitter.send(SseEmitter.event().name("reconnect").data("{}"));
					stop();
					emitter.complete();
					return;
				}
				if (!now.isBefore(heartbeat)) {
					emitter.send(SseEmitter.event().name("heartbeat").data(now.toString()));
					heartbeat = now.plusSeconds(15);
				}
				for (CurrencyPair pair : requested) {
					AggregatedBook book = books.snapshot(pair);
					Top top = Top.of(book);
					if (!top.equals(previous.put(pair, top))) {
						var update = new Update(pair.symbol(), book.asOf(), top.state(), top.bid(), top.ask(), top.spreadPips());
						emitter.send(SseEmitter.event().name("book").data(update, MediaType.APPLICATION_JSON));
					}
				}
				scheduleNext();
			}
			catch (IOException disconnected) {
				stop();
			}
			catch (RuntimeException failure) {
				stop();
				emitter.completeWithError(failure);
			}
		}

		private synchronized void scheduleNext() {
			writer = null;
			if (!closed) {
				long remaining = closing ? 0 : Duration.between(books.clock().instant(), reconnectAt).toNanos();
				pending = scheduler.schedule(this::dispatch, Math.min(TimeUnit.MILLISECONDS.toNanos(200), remaining),
						TimeUnit.NANOSECONDS);
			}
		}

	}

	record Update(String pair, Instant asOf, BookState state, Side bid, Side ask, BigDecimal spreadPips) {
	}

	private record Top(BookState state, Side bid, Side ask, BigDecimal spreadPips) {

		static Top of(AggregatedBook book) {
			TopOfBook top = book.topOfBook();
			return new Top(book.state(), top.bid().map(Side::of).orElse(null), top.ask().map(Side::of).orElse(null),
					top.spreadPips().orElse(null));
		}
	}

	record Side(String provider, BigDecimal price, BigDecimal amount) {

		static Side of(BookLevel level) {
			return new Side(level.providerId(), level.price(), level.amount());
		}
	}

}
