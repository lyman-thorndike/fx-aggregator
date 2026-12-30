package com.lymanthorndike.fxaggregator.flags;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class KeycardTest {

	private final Keycard keycard = new Keycard("https://zone.example", "runtime", "urn:resource");
	private final HttpClient http = mock(HttpClient.class);

	@Test
	@Timeout(5)
	void stalledExchangeCannotHoldUpStartup() {
		var stalled = new CountDownLatch(1);
		assertEquals("", FlagConfiguration.fetchKey(() -> {
			stalled.await();
			return "late-key";
		}, System.nanoTime() + Duration.ofMillis(100).toNanos()));
	}

	@Test
	void malformedZoneDoesNotExposeConfigurationOrUseLocalKey(CapturedOutput output) throws Exception {
		try (var flags = new FlagConfiguration().featureFlags(Clock.fixed(Instant.EPOCH, ZoneOffset.UTC),
				new JsonMapper(), false, "https://invalid-canary", "runtime", "resource", "service", "key-canary")) {
			assertEquals("defaults", flags.status().source());
		}
		assertTrue(output.getAll().contains("Invalid Keycard configuration"));
		assertFalse(output.getAll().contains("canary"));
	}

	@Test
	void invalidCredentialFallsBackWithoutLoggingSecrets(CapturedOutput output) throws Exception {
		stubExchange(response(200, "{\"access_token\":\"sdk-canary\\ninvalid\"}"));
		String key = keycard.sdkKey(http, new JsonMapper());
		assertEquals("sdk-canary\ninvalid", key);
		try (var flags = new LaunchDarklyFlags(key, Duration.ZERO, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))) {
			assertTrue(flags.enabled("flag", true, FeatureFlags.SERVICE));
			assertFalse(flags.enabled("flag", false, FeatureFlags.SERVICE));
			assertEquals("defaults", flags.status().source());
		}
		assertTrue(output.getAll().contains("source=defaults"));
		assertFalse(output.getAll().contains("sdk-canary"));
		assertFalse(output.getAll().contains("identity-canary"));
	}

	@Test
	void ignoresErrorBodies(CapturedOutput output) throws Exception {
		stubExchange(response(403, "{\"access_token\":\"secret-canary\"}"));
		assertEquals("", keycard.sdkKey(http, new JsonMapper()));
		assertFalse(output.getAll().contains("canary"));
	}

	private void stubExchange(HttpResponse<String> token) throws Exception {
		var identity = response(200, "identity-canary");
		when(http.<String>send(any(HttpRequest.class), any())).thenReturn(identity).thenReturn(token);
	}

	@SuppressWarnings("unchecked")
	private HttpResponse<String> response(int status, String body) {
		HttpResponse<String> response = mock(HttpResponse.class);
		when(response.statusCode()).thenReturn(status);
		when(response.body()).thenReturn(body);
		return response;
	}

}
