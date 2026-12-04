package dev.polnoch.objective;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.SplittableRandom;

/**
 * Seeded choices of a round: which slots get the items, in which order the buttons go.
 * Each choice has its own random stream derived from the round seed and a name (the task id),
 * so it does not depend on the order in which tasks start: the same seed always gives the same layout.
 */
public final class SlotPicker {
	private SlotPicker() {
	}

	/** {@code count} different elements of {@code options}, in a seeded order. */
	public static <T> List<T> pick(List<T> options, int count, long seed, String name) {
		if (count < 0 || count > options.size()) {
			throw new IllegalArgumentException("cannot pick " + count + " of " + options.size());
		}

		List<T> pool = new ArrayList<>(options);
		SplittableRandom random = random(seed, name);

		for (int i = 0; i < count; i++) {
			Collections.swap(pool, i, i + random.nextInt(pool.size() - i));
		}

		return List.copyOf(pool.subList(0, count));
	}

	/** A random stream for one named choice of a round. */
	public static SplittableRandom random(long seed, String name) {
		long hash = seed;

		for (int i = 0; i < name.length(); i++) {
			hash = hash * 31 + name.charAt(i);
		}

		return new SplittableRandom(mix(hash));
	}

	/** SplitMix64 finaliser: spreads close inputs far apart. */
	static long mix(long value) {
		long z = value + 0x9E3779B97F4A7C15L;
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}
}
