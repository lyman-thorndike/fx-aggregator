package com.lymanthorndike.fxaggregator.provider;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Locale;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.lymanthorndike.fxaggregator.flags.FeatureFlags;

@SpringBootTest
class ProviderControllerTest {

	@Autowired
	private WebApplicationContext context;

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).build();
	}

	@Test
	void listsTheProviders() throws Exception {
		String body = mvc.perform(get("/api/providers"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(5))
			.andExpect(jsonPath("$[0].id").value("halvorsen"))
			.andExpect(jsonPath("$[0].name").value("Halvorsen Bank"))
			.andExpect(jsonPath("$[0].type").value("BANK"))
			.andExpect(jsonPath("$[0].execution").value("FIRM"))
			.andExpect(jsonPath("$[0].pairs[0]").value("EUR/USD"))
			.andExpect(jsonPath("$[1].name").value("Meridian Securities"))
			.andExpect(jsonPath("$[1].type").value("NON_BANK_MARKET_MAKER"))
			.andExpect(jsonPath("$[1].execution").value("LAST_LOOK"))
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertLooksReal(body);
	}

	@Test
	void providerTypesCanBeHiddenAndRestoredBetweenRequests() throws Exception {
		var flags = mock(FeatureFlags.class);
		when(flags.enabled("book-show-provider-types", true, FeatureFlags.SERVICE)).thenReturn(false, true);
		var controller = new ProviderController(context.getBean(ProviderRegistry.class), flags);
		var api = MockMvcBuilders.standaloneSetup(controller).build();
		api.perform(get("/api/providers"))
			.andExpect(jsonPath("$.length()").value(5))
			.andExpect(jsonPath("$[*].type").isEmpty())
			.andExpect(jsonPath("$[0].execution").value("FIRM"));
		api.perform(get("/api/providers"))
			.andExpect(jsonPath("$[0].type").value("BANK"));
	}

	@Test
	void offlineStatusExposesOnlyAvailabilityAndUpdateTime() throws Exception {
		mvc.perform(get("/api/flags/status"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(3))
			.andExpect(jsonPath("$.source").value("defaults"))
			.andExpect(jsonPath("$.initialised").value(false))
			.andExpect(jsonPath("$.lastUpdate").hasJsonPath());
	}

	@Test
	void showsAProvidersLadder() throws Exception {
		String body = mvc.perform(get("/api/providers/meridian/quotes/EURUSD"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.provider").value("meridian"))
			.andExpect(jsonPath("$.pair").value("EUR/USD"))
			.andExpect(jsonPath("$.updatedAt").isString())
			.andExpect(jsonPath("$.levels.length()").value(4))
			.andExpect(jsonPath("$.levels[0].quoteId").isString())
			.andExpect(jsonPath("$.levels[0].amount").value(1_000_000))
			.andExpect(jsonPath("$.levels[0].bid").isNumber())
			.andExpect(jsonPath("$.levels[0].ask").isNumber())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertLooksReal(body);
	}

	@Test
	void unknownProviderOrPairIsNotFound() throws Exception {
		mvc.perform(get("/api/providers/nobody/quotes/EURUSD")).andExpect(status().isNotFound());
		mvc.perform(get("/api/providers/meridian/quotes/EURXYZ")).andExpect(status().isNotFound());
	}

	private static void assertLooksReal(String body) {
		String lower = body.toLowerCase(Locale.ROOT);
		for (String word : new String[] { "mock", "simulat", "demo", "test" }) {
			assertFalse(lower.contains(word), "response mentions " + word + ": " + body);
		}
	}

}
