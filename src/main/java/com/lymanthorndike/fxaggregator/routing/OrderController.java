package com.lymanthorndike.fxaggregator.routing;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.lymanthorndike.fxaggregator.book.Books;
import com.lymanthorndike.fxaggregator.pair.CurrencyPair;
import com.lymanthorndike.fxaggregator.provider.ProviderRegistry;

@RestController
@RequestMapping("/api/orders")
@RegisterReflectionForBinding({ OrderController.Ticket.class, Order.class, Order.Attempt.class })
class OrderController {
	private final Books books;
	private final ProviderRegistry providers;
	private final Clock clock;
	private final AtomicInteger sequence = new AtomicInteger();
	private final ConcurrentSkipListMap<String, Order> orders = new ConcurrentSkipListMap<>();

	OrderController(Books books, ProviderRegistry providers, Clock clock) {
		this.books = books;
		this.providers = providers;
		this.clock = clock;
	}

	record Ticket(String pair, String side, BigDecimal amount, String client) {}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Order submit(@RequestBody Ticket ticket) throws InterruptedException {
		var pair = CurrencyPair.fromCode(ticket.pair()).orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST));
		if (!("BUY".equalsIgnoreCase(ticket.side()) || "SELL".equalsIgnoreCase(ticket.side()))
				|| ticket.amount() == null || ticket.amount().signum() <= 0 || ticket.amount().scale() > 2
				|| ticket.amount().precision() - (long) ticket.amount().scale() > 15
				|| ticket.client() != null && ticket.client().length() > 100) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
		}
		int number = sequence.updateAndGet(previous -> Math.min(previous + 1, 1_000_000));
		if (number > 999_999) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
		}
		String id = String.format(Locale.ROOT, "FXA-ORD-%06d", number);
		var router = new OrderRouter(new BestPrice(), (level, side, size) -> {
			var provider = providers.byId(level.providerId()).orElseThrow();
			var start = clock.instant();
			var hold = provider.config().typicalHoldTime();
			Thread.sleep(hold);
			return new OrderRouter.Decision(hold.toMillis(), provider.accepts(pair, side, start));
		});
		var order = router.route(id, books.snapshot(pair), Side.valueOf(ticket.side().toUpperCase(Locale.ROOT)),
				ticket.amount(), ticket.client());
		orders.put(id, order);
		return order;
	}

	@GetMapping
	List<Order> history() {
		return List.copyOf(orders.descendingMap().values());
	}

	@GetMapping("/{id}")
	Order find(@PathVariable String id) {
		var order = orders.get(id);
		if (order == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		return order;
	}
}
