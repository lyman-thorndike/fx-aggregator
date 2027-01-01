package com.lymanthorndike.fxaggregator.client;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/clients")
record ClientController(Clients clients) {
	@GetMapping
	List<Client> list() {
		return clients.all();
	}

	@GetMapping("/{id}")
	Client find(@PathVariable String id) {
		return clients.byId(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
	}
}
