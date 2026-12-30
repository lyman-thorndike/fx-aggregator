package com.lymanthorndike.fxaggregator.flags;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.slf4j.LoggerFactory;

import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.Components;
import com.launchdarkly.sdk.server.LDClient;
import com.launchdarkly.sdk.server.LDConfig;

final class LaunchDarklyFlags implements FeatureFlags, AutoCloseable {

	private final LDClient client;
	private volatile Instant lastUpdate;

	LaunchDarklyFlags(String key, Duration wait, Clock clock) {
		client = start(key, wait);
		var log = LoggerFactory.getLogger(LaunchDarklyFlags.class);
		if (!client.isOffline()) {
			client.getDataSourceStatusProvider().addStatusListener(status ->
					log.info("Flag stream state={}", status.getState()));
		}
		client.getFlagTracker().addFlagChangeListener(event -> lastUpdate = clock.instant());
		if (ready()) {
			lastUpdate = clock.instant();
		}
		Status status = status();
		log.info("Flags source={}, SDK initialised={}",
				status.source(), status.initialised());
	}

	private static LDClient start(String key, Duration wait) {
		var config = new LDConfig.Builder().logging(Components.noLogging()).startWait(wait);
		if (key != null && !key.isBlank()) {
			try {
				return new LDClient(key, config.build());
			}
			catch (RuntimeException unavailable) {
				return new LDClient("", config.offline(true).build());
			}
		}
		return new LDClient("", config.offline(true).build());
	}

	private boolean ready() {
		return !client.isOffline() && client.isInitialized();
	}

	@Override
	public boolean enabled(String key, boolean fallback, Context context) {
		if (!ready()) {
			return fallback;
		}
		var target = LDContext.builder(context.key()).kind(context.kind()).build();
		return client.boolVariation(key, target, fallback);
	}

	@Override
	public Status status() {
		boolean initialised = ready();
		return new Status(initialised ? "launchdarkly" : "defaults", initialised, lastUpdate);
	}

	@Override
	public void close() throws IOException {
		client.close();
	}

}
