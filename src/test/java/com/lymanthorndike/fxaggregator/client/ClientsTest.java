package com.lymanthorndike.fxaggregator.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ClientsTest {
	@Test
	void loadsAndServesConfiguredClients() throws Exception {
		var environment = new StandardEnvironment();
		environment.getPropertySources().addFirst(new ResourcePropertySource("classpath:application.properties"));
		var directory = Binder.get(environment).bind("fx", ClientConfiguration.Directory.class).get();
		var clients = new ClientConfiguration().clients(directory);
		assertEquals(List.of(
				new Client("FXA-CLI-000001", "Corvane Partners", "hedge fund", 1),
				new Client("FXA-CLI-000002", "Brackwater Regional Bank", "bank", 2),
				new Client("FXA-CLI-000003", "Aldermoor Foods Treasury", "corporate", 3),
				new Client("FXA-CLI-000004", "Pellow & Hart Wealth", "wealth manager", 2)), clients.all());
		var mvc = MockMvcBuilders.standaloneSetup(new ClientController(clients)).build();
		mvc.perform(get("/api/clients")).andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(4))
			.andExpect(jsonPath("$[2].type").value("corporate"))
			.andExpect(jsonPath("$[2].tier").value(3));
		mvc.perform(get("/api/clients/FXA-CLI-000004")).andExpect(status().isOk())
			.andExpect(jsonPath("$.name").value("Pellow & Hart Wealth"));
		mvc.perform(get("/api/clients/unknown")).andExpect(status().isNotFound());
	}

	@Test
	void rejectsAmbiguousIds() {
		var client = new Client("FXA-CLI-000001", "Corvane Partners", "hedge fund", 1);
		assertThrows(IllegalArgumentException.class, () -> new Clients(List.of(client, client)));
	}
}
