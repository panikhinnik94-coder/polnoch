package dev.polnoch.player;

import java.util.Arrays;
import java.util.Collection;
import java.util.Optional;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;
import dev.polnoch.data.ContentManager;

/**
 * The numbers of one player as their habits change them: every stat starts at its base (1 for a factor, 0 for an
 * extra), the habits' additions are summed, then their factors multiplied. Immutable; the body makes a new one when
 * the habits change.
 */
public final class Stats {
	public static final Stats NONE = new Stats(base());

	private final double[] values;

	private Stats(double[] values) {
		this.values = values;
	}

	private static double[] base() {
		double[] values = new double[Stat.values().length];

		for (Stat stat : Stat.values()) {
			values[stat.ordinal()] = stat.base();
		}

		return values;
	}

	/** The stats of a player with these habits (unknown habit ids are skipped with a warning). */
	public static Stats of(Collection<Identifier> habits) {
		double[] values = base();
		double[] factors = new double[values.length];
		Arrays.fill(factors, 1.0);

		for (Identifier id : habits) {
			Optional<HabitDefinition> habit = ContentManager.HABIT.get(id);

			if (habit.isEmpty()) {
				Polnoch.LOGGER.warn("Unknown habit {} (habits: {})", id, ContentManager.HABIT.entries().keySet());
				continue;
			}

			for (HabitDefinition.Modifier modifier : habit.get().modifiers()) {
				int index = modifier.stat().ordinal();
				modifier.add().ifPresent(value -> values[index] += value);
				modifier.multiply().ifPresent(value -> factors[index] *= value);
			}
		}

		for (int i = 0; i < values.length; i++) {
			values[i] *= factors[i];
		}

		return new Stats(values);
	}

	public double get(Stat stat) {
		return this.values[stat.ordinal()];
	}

	/** An added stat as a whole number (extra slots, extra self revives). */
	public int count(Stat stat) {
		return (int) Math.round(get(stat));
	}

	@Override
	public String toString() {
		StringBuilder text = new StringBuilder("Stats[");

		for (Stat stat : Stat.values()) {
			if (get(stat) != stat.base()) {
				text.append(stat.id()).append('=').append(get(stat)).append(' ');
			}
		}

		return text.append(']').toString();
	}
}
