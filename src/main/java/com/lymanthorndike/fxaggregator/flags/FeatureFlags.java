package com.lymanthorndike.fxaggregator.flags;

import java.time.Instant;

public interface FeatureFlags {

	Context SERVICE = new Context("service", "fx-aggregator");

	boolean enabled(String key, boolean fallback, Context context);

	Status status();

	record Context(String kind, String key) {}

	record Status(String source, boolean initialised, Instant lastUpdate) {}

}
