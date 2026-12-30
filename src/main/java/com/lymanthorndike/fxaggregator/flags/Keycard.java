package com.lymanthorndike.fxaggregator.flags;

import static java.net.URLEncoder.encode;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import tools.jackson.databind.json.JsonMapper;

record Keycard(String zone, String clientId, String resource) {

	private static final String IDENTITY = "http://metadata.google.internal/computeMetadata/v1/"
			+ "instance/service-accounts/default/identity";
	private static final Duration TIMEOUT = Duration.ofMillis(1500);

	String sdkKey(HttpClient http, JsonMapper json) {
		try {
			HttpRequest identity = HttpRequest.newBuilder(URI.create(IDENTITY + "?audience="
					+ encode(zone, UTF_8) + "&format=full"))
					.header("Metadata-Flavor", "Google").timeout(TIMEOUT).build();
			String assertion = send(http, identity).strip();
			if (assertion.isEmpty()) {
				return "";
			}
			String form = "grant_type=client_credentials&client_assertion_type="
					+ encode("urn:ietf:params:oauth:client-assertion-type:jwt-bearer", UTF_8)
					+ "&client_assertion=" + encode(assertion, UTF_8)
					+ "&client_id=" + encode(clientId, UTF_8) + "&resource=" + encode(resource, UTF_8);
			HttpRequest token = HttpRequest.newBuilder(URI.create(zone + "/oauth/2/token"))
					.header("Content-Type", "application/x-www-form-urlencoded")
					.header("Accept", "application/json").timeout(TIMEOUT)
					.POST(HttpRequest.BodyPublishers.ofString(form)).build();
			return json.readTree(send(http, token)).path("access_token").asString("");
		}
		catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			return "";
		}
		catch (IOException | RuntimeException unavailable) {
			return "";
		}
	}

	private static String send(HttpClient http, HttpRequest request) throws IOException, InterruptedException {
		var response = http.send(request, HttpResponse.BodyHandlers.ofString());
		return response.statusCode() == 200 ? response.body() : "";
	}

}
