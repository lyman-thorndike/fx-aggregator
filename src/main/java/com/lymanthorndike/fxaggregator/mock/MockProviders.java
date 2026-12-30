package com.lymanthorndike.fxaggregator.mock;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

import com.lymanthorndike.fxaggregator.provider.ExecutionStyle;
import com.lymanthorndike.fxaggregator.provider.LiquidityKind;
import com.lymanthorndike.fxaggregator.provider.LiquidityProvider;
import com.lymanthorndike.fxaggregator.provider.ProviderConfig;
import com.lymanthorndike.fxaggregator.provider.ProviderType;

/**
 * The five mock liquidity providers and their personalities. The names are fictional.
 * Every start uses the same providers and the same seed, so a restart doesn't change
 * what the prices look like.
 */
public final class MockProviders {

	/** The fixed seed for the mock market. */
	public static final long SEED = 0x4C54_4658_0001L;

	static final Personality HALVORSEN = new Personality("halvorsen", "Halvorsen Bank", "HLV", 0,
			new ProviderConfig(ProviderType.BANK, ExecutionStyle.FIRM, Duration.ZERO, Duration.ofMillis(1_000),
					LiquidityKind.FULL_AMOUNT),
			0.75, 0.15, 0.2, 0.45, 250, 250, 0, 0, 0, millions(5, 10, 25, 50));

	static final Personality MERIDIAN = new Personality("meridian", "Meridian Securities", "MRD", 1,
			new ProviderConfig(ProviderType.NON_BANK_MARKET_MAKER, ExecutionStyle.LAST_LOOK, Duration.ofMillis(80),
					Duration.ofMillis(500), LiquidityKind.SWEEPABLE),
			0.2, 0.1, 0.3, 0.15, 100, 100, 0, 0, 0, millions(1, 3, 5, 10));

	static final Personality CASTELLAN = new Personality("castellan", "Castellan Markets", "CSM", 2,
			new ProviderConfig(ProviderType.BANK, ExecutionStyle.LAST_LOOK, Duration.ofMillis(30),
					Duration.ofMillis(3_000), LiquidityKind.SWEEPABLE),
			0.95, 0.15, 0.5, 0.1, 500, 2_000, 0, 0, 0, millions(1, 2, 3));

	static final Personality NORTHGATE = new Personality("northgate", "Northgate Liquidity", "NGL", 1,
			new ProviderConfig(ProviderType.NON_BANK_MARKET_MAKER, ExecutionStyle.LAST_LOOK, Duration.ofMillis(40),
					Duration.ofMillis(1_000), LiquidityKind.SWEEPABLE),
			0.3, 0.1, 0.3, 0.2, 100, 100, 0.3, 3_000, 12_000, millions(1, 2, 5));

	static final Personality ASHBY_ROWE = new Personality("ashby-rowe", "Ashby & Rowe", "ASR", 1,
			new ProviderConfig(ProviderType.BANK, ExecutionStyle.LAST_LOOK, Duration.ofMillis(20),
					Duration.ofMillis(1_000), LiquidityKind.SWEEPABLE),
			0.5, 0.15, 0.3, 0.1, 200, 200, 0, 0, 0, millions(2, 5, 10, 20));

	static final List<Personality> PERSONALITIES = List.of(HALVORSEN, MERIDIAN, CASTELLAN, NORTHGATE, ASHBY_ROWE);

	private MockProviders() {
	}

	/** The five providers, quoting from the given clock with the fixed seed. */
	public static List<LiquidityProvider> create(Clock clock) {
		return create(clock, SEED);
	}

	static List<LiquidityProvider> create(Clock clock, long seed) {
		MarketModel market = new MarketModel(seed);
		return PERSONALITIES.stream()
			.<LiquidityProvider>map(personality -> new MockLiquidityProvider(personality, market, seed, clock))
			.toList();
	}

	private static List<BigDecimal> millions(long... amounts) {
		return Arrays.stream(amounts).mapToObj(m -> BigDecimal.valueOf(m * 1_000_000)).toList();
	}

}
