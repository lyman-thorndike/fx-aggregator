package com.lymanthorndike.fxaggregator.book;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.beans.factory.annotation.Value;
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

	BookStreamController(Books books, ScheduledExecutorService scheduler,
			@Value("${book.stream.lifetime:15m}") Duration lifetime) {
		if (lifetime.compareTo(Duration.ofMillis(1)) < 0 || lifetime.compareTo(Duration.ofMinutes(15)) > 0) {
			throw new IllegalArgumentException("book.stream.lifetime must be between 1ms and 15m");
		}
		this.books = books;
		this.scheduler = scheduler;
		this.lifetime = lifetime;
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

	private final class Subscription implements Runnable {

		private final Set<CurrencyPair> requested;
		private final EnumMap<CurrencyPair, Top> previous = new EnumMap<>(CurrencyPair.class);
		private final SseEmitter emitter = new SseEmitter(lifetime.toMillis() + 1000);
		private final Instant opened = books.clock().instant();
		private final Instant deadline = opened.plus(lifetime);
		private Instant heartbeat = opened.plusSeconds(15);
		private ScheduledFuture<?> pending;
		private boolean closed;

		Subscription(Set<CurrencyPair> requested) {
			this.requested = requested;
		}

		SseEmitter start() {
			emitter.onCompletion(this::stop);
			emitter.onTimeout(this::stop);
			emitter.onError(error -> stop());
			run();
			return emitter;
		}

		private synchronized void stop() {
			closed = true;
			if (pending != null) {
				pending.cancel(false);
			}
		}

		@Override
		public void run() {
			try {
				Instant now = books.clock().instant();
				if (!now.isBefore(deadline)) {
					emitter.send(SseEmitter.event().name("reconnect").data("{}"));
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
			if (!closed) {
				long remaining = Duration.between(books.clock().instant(), deadline).toNanos();
				pending = scheduler.schedule(this, Math.min(TimeUnit.MILLISECONDS.toNanos(200), remaining),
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
