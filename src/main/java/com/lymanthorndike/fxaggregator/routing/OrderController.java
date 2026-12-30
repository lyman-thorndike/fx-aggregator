package com.lymanthorndike.fxaggregator.routing;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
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

@RestController
@RequestMapping("/api/orders")
@RegisterReflectionForBinding({ OrderController.Ticket.class, Order.class, Order.Attempt.class })
class OrderController {
	private final Books books;
	private final ProviderRegistry providers;
	private final Clock clock;
	private final Clients clients;
	private final Semaphore routeSlots = new Semaphore(8);
	static final int HISTORY_LIMIT = 100;
	private final LinkedHashMap<String, Order> orders = new LinkedHashMap<>();

	OrderController(Books books, ProviderRegistry providers, Clock clock, Clients clients) {
		this.books = books;
		this.providers = providers;
		this.clock = clock;
		this.clients = clients;
	}

	record Ticket(String pair, String side, BigDecimal amount, String clientId) {}

	private static class InvalidClient extends RuntimeException {
		InvalidClient(String message) {
			super(message);
		}
	}

	@ExceptionHandler(InvalidClient.class)
	ProblemDetail invalidClient(InvalidClient error) {
		return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, error.getMessage());
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Order submit(@RequestBody Ticket ticket) throws InterruptedException {
		var pair = CurrencyPair.fromCode(ticket.pair()).orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
		if (!("BUY".equalsIgnoreCase(ticket.side()) || "SELL".equalsIgnoreCase(ticket.side()))
				|| ticket.amount() == null || ticket.amount().signum() <= 0
				|| ticket.amount().precision() - (long) ticket.amount().scale() > 15
				|| ticket.amount().stripTrailingZeros().scale() > 2) {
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
		String id = "FXA-ORD-" + UUID.randomUUID();
		var router = new OrderRouter(new BestPrice(), (level, side, size) -> {
			var provider = providers.byId(level.providerId()).orElseThrow();
			var start = clock.instant();
			var hold = provider.config().typicalHoldTime();
			Thread.sleep(hold);
			return new OrderRouter.Decision(hold.toMillis(), provider.accepts(pair, side, start));
		});
		var order = router.route(id, () -> books.snapshot(pair), Side.valueOf(ticket.side().toUpperCase(Locale.ROOT)),
				ticket.amount().setScale(2), client);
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
