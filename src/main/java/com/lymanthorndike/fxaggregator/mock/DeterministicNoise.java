package com.lymanthorndike.fxaggregator.mock;

/**
 * Seeded, stateless pseudo-random numbers for the mock market. The same seed and the
 * same inputs always give the same output, so mock prices can be computed for any
 * instant on demand, with no ticking thread and no history to replay.
 */
final class DeterministicNoise {

	private static final long GOLDEN_GAMMA = 0x9E3779B97F4A7C15L;

	private final long seed;

	DeterministicNoise(long seed) {
		this.seed = seed;
	}

	/** A well-mixed 64-bit hash of the seed and the given inputs. */
	long hash(long... parts) {
		long h = mix(seed);
		for (long part : parts) {
			h = mix(h ^ mix(part + GOLDEN_GAMMA));
		}
		return h;
	}

	/** A number in {@code [0, 1)} determined by the inputs. */
	double uniform(long... parts) {
		return (hash(parts) >>> 11) * 0x1.0p-53;
	}

	/** A number in {@code [-1, 1)} determined by the inputs. */
	double signed(long... parts) {
		return uniform(parts) * 2 - 1;
	}

	/**
	 * Smooth value noise in {@code [-1, 1]}: a random value at every multiple of
	 * {@code periodMillis}, eased between them. It is continuous in time, and changes by
	 * at most {@code 3 / periodMillis} per millisecond.
	 */
	double smooth(long stream, long epochMillis, long periodMillis) {
		long knot = Math.floorDiv(epochMillis, periodMillis);
		double fraction = (epochMillis - knot * periodMillis) / (double) periodMillis;
		double from = signed(stream, knot);
		double to = signed(stream, knot + 1);
		double eased = fraction * fraction * (3 - 2 * fraction);
		return from + (to - from) * eased;
	}

	// SplitMix64's finaliser.
	private static long mix(long z) {
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}

}
