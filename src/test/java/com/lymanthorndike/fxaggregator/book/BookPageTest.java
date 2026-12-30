package com.lymanthorndike.fxaggregator.book;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
class BookPageTest {

	@Test
	void servesBookAndLocalAssetsAtRoot(@Autowired WebApplicationContext context) throws Exception {
		var mvc = MockMvcBuilders.webAppContextSetup(context).build();
		mvc.perform(get("/"))
			.andExpect(status().isOk())
			.andExpect(forwardedUrl("index.html"));
		for (String path : new String[] { "/index.html", "/book.js", "/book.css", "/tokens.css", "/monogram.svg" }) {
			mvc.perform(get(path)).andExpect(status().isOk());
		}
	}

}
