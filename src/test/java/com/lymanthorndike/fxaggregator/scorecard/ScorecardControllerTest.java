package com.lymanthorndike.fxaggregator.scorecard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
class ScorecardControllerTest {
	@Test
	void batchFeedsHistoryAndScorecards(@Autowired WebApplicationContext context, @Autowired Scorecards scores)
			throws Exception {
		var mvc = MockMvcBuilders.webAppContextSetup(context).build();
		for (int invalid : new int[] { 0, -1, 501 }) {
			mvc.perform(post("/api/orders/batch").contentType(MediaType.APPLICATION_JSON)
					.content("{\"count\":" + invalid + "}")).andExpect(status().isBadRequest());
		}
		mvc.perform(post("/api/orders/batch").contentType(MediaType.APPLICATION_JSON).content("{\"count\":8}"))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.count").value(8));
		mvc.perform(get("/api/orders")).andExpect(jsonPath("$.length()").value(8))
				.andExpect(jsonPath("$[*].client.id", org.hamcrest.Matchers.hasSize(8)))
				.andExpect(jsonPath("$[0].attempts[0].decidedAt").isString());
		mvc.perform(get("/api/scorecards")).andExpect(jsonPath("$.length()").value(5));
		mvc.perform(get("/api/scorecards/meridian")).andExpect(status().isOk())
				.andExpect(jsonPath("$.provider").value("meridian"))
				.andExpect(jsonPath("$.pairs['USD/JPY'].attempts").isNumber())
				.andExpect(jsonPath("$.markoutConvention").isString());
		mvc.perform(get("/api/scorecards/unknown")).andExpect(status().isNotFound());
		var cards = scores.snapshot();
		assertTrue(cards.stream().mapToLong(card -> card.overall().attempts()).sum() >= 8);
		for (var card : cards) {
			assertEquals(card.overall().attempts(), card.pairs().values().stream().mapToLong(Scorecards.Metrics::attempts).sum());
		}
	}
}
