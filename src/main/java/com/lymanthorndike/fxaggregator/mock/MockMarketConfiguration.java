package com.lymanthorndike.fxaggregator.mock;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.lymanthorndike.fxaggregator.provider.ProviderRegistry;

/** Wires the mock liquidity providers in as the service's providers. */
@Configuration(proxyBeanMethods = false)
class MockMarketConfiguration {

	@Bean
	ProviderRegistry providerRegistry(Clock clock) {
		return new ProviderRegistry(MockProviders.create(clock));
	}

}
