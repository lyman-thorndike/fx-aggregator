package com.lymanthorndike.fxaggregator.client;

import java.util.List;
import java.util.Optional;

public record Clients(List<Client> all) {
	public Clients {
		all = List.copyOf(all);
		if (all.isEmpty() || all.stream().map(Client::id).distinct().count() != all.size()) {
			throw new IllegalArgumentException("Configure clients with unique IDs.");
		}
	}

	public Optional<Client> byId(String id) {
		return all.stream().filter(client -> client.id().equals(id)).findFirst();
	}
}
