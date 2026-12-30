package com.lymanthorndike.fxaggregator.flags;

import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;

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
			@Value("${flags.resource}") String resource) {
		long deadline = System.nanoTime() + Duration.ofMillis(4500).toNanos();
		String key = "";
		if (!offline) {
			if (System.getenv("K_SERVICE") == null) {
				key = System.getenv("LAUNCHDARKLY_SDK_KEY");
			}
			else if (zone.startsWith("https://")) {
				try (var http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()) {
					key = new Keycard(zone, clientId, resource).sdkKey(http, json);
				}
			}
		}
		return new LaunchDarklyFlags(key, Duration.ofNanos(Math.max(0, deadline - System.nanoTime())), clock);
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
