package com.lymanthorndike.fxaggregator.routing;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.lymanthorndike.fxaggregator.book.Books;
import com.lymanthorndike.fxaggregator.client.Client;
import com.lymanthorndike.fxaggregator.client.Clients;
import com.lymanthorndike.fxaggregator.pair.CurrencyPair;
import com.lymanthorndike.fxaggregator.provider.ProviderRegistry;
import com.lymanthorndike.fxaggregator.routing.Order.TimeInForce;
import com.lymanthorndike.fxaggregator.scorecard.Scorecards;

@RestController
@RequestMapping("/api/orders")
@RegisterReflectionForBinding({ OrderController.Ticket.class, OrderController.Batch.class, Order.class, Order.Attempt.class })
class OrderController {
	private final Books books;
	private final ProviderRegistry providers;
	private final Clock clock;
	private final Clients clients;
	private final Scorecards scorecards;
	private final Semaphore routeSlots = new Semaphore(8);
	static final int HISTORY_LIMIT = 100;
	private final LinkedHashMap<String, Order> orders = new LinkedHashMap<>();

	OrderController(Books books, ProviderRegistry providers, Clock clock, Clients clients, Scorecards scorecards) {
		this.books = books;
		this.providers = providers;
		this.clock = clock;
		this.clients = clients;
		this.scorecards = scorecards;
	}

	record Ticket(String pair, String side, BigDecimal amount, String clientId, BigDecimal limitPrice, String timeInForce) {
		Ticket(String pair, String side, BigDecimal amount, String clientId) {
			this(pair, side, amount, clientId, null, null);
		}
	}

	private static class InvalidClient extends RuntimeException {
		InvalidClient(String message) {
			super(message);
		}
	}

	@ExceptionHandler(InvalidClient.class)
	ProblemDetail invalidClient(InvalidClient error) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, error.getMessage());
	}

	record Batch(int count) {}

	@PostMapping("/batch")
	@ResponseStatus(HttpStatus.CREATED)
	Batch batch(@RequestBody Batch batch) throws InterruptedException, ExecutionException {
		if (batch.count() < 1 || batch.count() > 500) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		int workers = Math.min(7, batch.count());
		if (!routeSlots.tryAcquire(workers)) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
		try (var pool = Executors.newFixedThreadPool(workers, Thread.ofVirtual().factory())) {
			var random = new Random(7);
			var pairs = CurrencyPair.values();
			var tasks = new ArrayList<Callable<Order>>();
			for (int index = 0; index < batch.count(); index++) {
				var pair = pairs[random.nextInt(pairs.length)];
				var amount = BigDecimal.valueOf(random.nextInt(1, 13) * 100_000L);
				var client = clients.all().get(index % clients.all().size());
				var ticket = new Ticket(pair.symbol(), random.nextBoolean() ? "BUY" : "SELL", amount, client.id());
				tasks.add(() -> execute(ticket, pair, client));
			}
			for (var result : pool.invokeAll(tasks)) result.get();
			return batch;
		} finally {
			routeSlots.release(workers);
		}
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Order submit(@RequestBody Ticket ticket) throws InterruptedException {
		var pair = CurrencyPair.fromCode(ticket.pair()).orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
		if (!("BUY".equalsIgnoreCase(ticket.side()) || "SELL".equalsIgnoreCase(ticket.side()))
				|| ticket.amount() == null || ticket.amount().signum() <= 0
				|| ticket.amount().precision() - (long) ticket.amount().scale() > 15
				|| ticket.amount().stripTrailingZeros().scale() > 2
				|| ticket.limitPrice() == null && ticket.timeInForce() != null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
		if (ticket.clientId() == null || ticket.clientId().isBlank()) {
			throw new InvalidClient("Client ID is required.");
		}
		var client = clients.byId(ticket.clientId()).orElseThrow(() ->
				new InvalidClient("Unknown client ID: " + ticket.clientId()));
		if (!routeSlots.tryAcquire()) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
		}
		try {
			return execute(ticket, pair, client);
		} finally {
			routeSlots.release();
		}
	}

	private Order execute(Ticket ticket, CurrencyPair pair, Client client) throws InterruptedException {
		var direction = Side.valueOf(ticket.side().toUpperCase(Locale.ROOT));
		var book = books.snapshot(pair);
		var limit = ticket.limitPrice();
		TimeInForce policy = null;
		if (limit != null) {
			var best = direction == Side.BUY ? book.topOfBook().ask() : book.topOfBook().bid();
			var collar = BigDecimal.valueOf(100, pair.scale() - 1);
			if (limit.signum() <= 0 || limit.precision() - (long) limit.scale() > 15
					|| limit.stripTrailingZeros().scale() > pair.scale()
					|| best.filter(level -> direction.cost(limit, level.price()).compareTo(collar) > 0).isPresent()) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
			}
			try {
				policy = ticket.timeInForce() == null ? TimeInForce.IOC : TimeInForce.valueOf(ticket.timeInForce());
			} catch (IllegalArgumentException invalid) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
			}
		}
		String id = "FXA-ORD-" + UUID.randomUUID();
		var router = new OrderRouter(new BestPrice(), (level, side, size) -> {
			var provider = providers.byId(level.providerId()).orElseThrow();
			var start = clock.instant();
			var hold = provider.config().typicalHoldTime();
			Thread.sleep(hold);
			return new OrderRouter.Decision(hold.toMillis(), provider.accepts(pair, side, start), clock.instant());
		});
		var order = router.route(id, book, () -> books.snapshot(pair), direction,
				ticket.amount().setScale(2), client, limit, policy);
		scorecards.record(order);
		remember(order);
		return order;
	}

	synchronized void remember(Order order) {
		orders.put(order.id(), order);
		if (orders.size() > HISTORY_LIMIT) {
			orders.pollFirstEntry();
		}
	}

	@GetMapping
	synchronized List<Order> history() {
		return List.copyOf(orders.reversed().values());
	}

	@GetMapping("/{id}")
	synchronized Order find(@PathVariable String id) {
		var order = orders.get(id);
		if (order == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		return order;
	}
}
