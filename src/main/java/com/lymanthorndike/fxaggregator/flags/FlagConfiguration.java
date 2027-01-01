package com.lymanthorndike.fxaggregator.flags;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.LoggerFactory;
import org.springframework.aot.hint.MemberCategory;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.aot.hint.TypeReference;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ImportRuntimeHints;

import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(FlagConfiguration.SdkJsonHints.class)
class FlagConfiguration {

	@Bean
	LaunchDarklyFlags featureFlags(Clock clock, JsonMapper json, @Value("${flags.offline:false}") boolean offline,
			@Value("${flags.zone}") String zone, @Value("${flags.client-id}") String clientId,
			@Value("${flags.resource}") String resource, @Value("${K_SERVICE:}") String service,
			@Value("${LAUNCHDARKLY_SDK_KEY:}") String localKey) {
		long deadline = System.nanoTime() + Duration.ofMillis(4500).toNanos();
		String key = "";
		if (!offline) {
			if (service.isBlank()) {
				key = localKey;
			}
			else if (!zone.matches("https://[a-z0-9]{26}\\.keycard\\.cloud") || clientId.isBlank() || resource.isBlank()) {
				LoggerFactory.getLogger(FlagConfiguration.class).warn("Invalid Keycard configuration. Using flag defaults.");
			}
			else {
				key = fetchKey(() -> {
					try (var http = HttpClient.newHttpClient()) {
						return new Keycard(zone, clientId, resource).sdkKey(http, json);
					}
				}, deadline);
				if (key.isBlank()) {
					LoggerFactory.getLogger(FlagConfiguration.class).warn("Flag credential unavailable. Using flag defaults.");
				}
			}
		}
		return new LaunchDarklyFlags(key, Duration.ofNanos(Math.max(0, deadline - System.nanoTime())), clock);
	}

	static String fetchKey(Callable<String> exchange, long deadline) {
		var task = new FutureTask<>(exchange);
		Thread.ofPlatform().daemon().start(task);
		try {
			return task.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS);
		}
		catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			return "";
		}
		catch (ExecutionException | TimeoutException unavailable) {
			return "";
		}
		finally {
			task.cancel(true);
		}
	}

	static class SdkJsonHints implements RuntimeHintsRegistrar {

		@Override
		public void registerHints(RuntimeHints hints, ClassLoader loader) {
			for (String type : new String[] { "FeatureFlag", "FeatureFlag$ClientSideAvailability",
					"FeatureFlag$Migration", "Rule", "Clause", "Target", "Operator", "Prerequisite", "Rollout",
					"RolloutKind", "VariationOrRollout", "WeightedVariation", "Segment", "SegmentRule", "SegmentTarget" }) {
				hints.reflection().registerType(TypeReference.of("com.launchdarkly.sdk.server.DataModel$" + type),
						MemberCategory.ACCESS_DECLARED_FIELDS, MemberCategory.INVOKE_DECLARED_CONSTRUCTORS,
						MemberCategory.UNSAFE_ALLOCATED);
			}
			for (String adapter : new String[] { "LDValueTypeAdapter", "LDContextTypeAdapter", "ContextKindTypeAdapter",
					"AttributeRefTypeAdapter", "EvaluationReasonTypeAdapter",
					"server.JsonHelpers$PostProcessingDeserializableTypeAdapterFactory",
					"server.DataModelSerialization$ClauseTypeAdapter", "server.DataModelSerialization$RolloutTypeAdapter",
					"server.DataModelSerialization$SegmentRuleTypeAdapter" }) {
				hints.reflection().registerType(TypeReference.of("com.launchdarkly.sdk." + adapter),
						MemberCategory.INVOKE_DECLARED_CONSTRUCTORS);
			}
		}

	}

}
