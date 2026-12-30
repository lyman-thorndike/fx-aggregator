package com.lymanthorndike.fxaggregator.provider;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The liquidity providers the desk is connected to, in a fixed order. */
public final class ProviderRegistry {

	private final Map<String, LiquidityProvider> byId = new LinkedHashMap<>();

	public ProviderRegistry(List<? extends LiquidityProvider> providers) {
		for (LiquidityProvider provider : providers) {
			if (byId.putIfAbsent(provider.id(), provider) != null) {
				throw new IllegalArgumentException("Duplicate provider id " + provider.id());
			}
		}
	}

	public List<LiquidityProvider> all() {
		return List.copyOf(byId.values());
	}

	public Optional<LiquidityProvider> byId(String id) {
		return Optional.ofNullable(byId.get(id));
	}

}
