package dev.polnoch.player;

import java.util.List;

import net.minecraft.resources.Identifier;

import dev.polnoch.Polnoch;

/**
 * Привычки — passive cards from the Bible. Since stage 5 a habit is content (type {@code habit},
 * {@link HabitDefinition}): what it changes is a list of modifiers of the player's {@link Stat}s in its JSON file, and
 * the code only asks {@link Stats}. These are the ids of the twelve habits of the Bible; a data pack may add more. A
 * player chooses up to {@link #SLOTS} in the loadout before a round (slots open with rank at stage 14; until then all
 * are open); the debug command {@code /polnoch trial habit} gives one directly.
 */
public final class Habit {
	/** Habit slots a player has (stage 14 opens 1 to 3 with rank; until then all three). */
	public static final int SLOTS = 3;

	/** «Лёгкий шаг»: −30 % walking noise. */
	public static final Identifier LIGHT_STEP = Polnoch.id("light_step");
	/** «Крепкие нервы»: holds the breath longer. */
	public static final Identifier STEADY_NERVES = Polnoch.id("steady_nerves");
	/** «Санитарная подготовка»: helps others up 40 % faster. */
	public static final Identifier MEDIC_TRAINING = Polnoch.id("medic_training");
	/** «Запасливый»: +1 consumable slot. */
	public static final Identifier HOARDER = Polnoch.id("hoarder");
	/** «Экономный»: the night vision device uses 25 % less. */
	public static final Identifier THRIFTY = Polnoch.id("thrifty");
	/** «Ловкач»: the lock pick works faster. */
	public static final Identifier NIMBLE_FINGERS = Polnoch.id("nimble_fingers");
	/** «Тёмная лошадка»: harder to see in the dark. */
	public static final Identifier DARK_HORSE = Polnoch.id("dark_horse");
	/** «Второе дыхание»: +25 % stamina. */
	public static final Identifier SECOND_WIND = Polnoch.id("second_wind");
	/** «Без паники»: shorter clouding. */
	public static final Identifier NO_PANIC = Polnoch.id("no_panic");
	/** «Мастер побега»: vaults over obstacles faster. */
	public static final Identifier ESCAPE_ARTIST = Polnoch.id("escape_artist");
	/** «Собиратель»: searches containers faster and quieter. */
	public static final Identifier SCAVENGER = Polnoch.id("scavenger");
	/** «Стальной хребет»: once per trial gets up alone. */
	public static final Identifier STEEL_SPINE = Polnoch.id("steel_spine");

	/** The habits of the Bible, in its order. */
	public static final List<Identifier> BIBLE = List.of(LIGHT_STEP, STEADY_NERVES, MEDIC_TRAINING, HOARDER, THRIFTY, NIMBLE_FINGERS, DARK_HORSE,
			SECOND_WIND, NO_PANIC, ESCAPE_ARTIST, SCAVENGER, STEEL_SPINE);

	private Habit() {
	}
}
