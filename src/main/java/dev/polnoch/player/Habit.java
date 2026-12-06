package dev.polnoch.player;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Привычки — passive cards from the Bible. The habit system with slots and number modifiers comes at stage 5 and its
 * unlocking at stage 14; stages 2 and 3 only need the hooks of the habits that touch the body and stealth. Until then a debug command
 * gives them ({@code /polnoch trial habit}). The numbers of the hooked habits live here until stage 5 moves them to
 * JSON (docs/BIBLE.md, «Где это в коде»).
 */
public enum Habit {
	/** «Лёгкий шаг»: −30 % walking noise. */
	LIGHT_STEP,
	/** «Крепкие нервы»: holds the breath longer. */
	STEADY_NERVES,
	/** «Санитарная подготовка»: helps others up 40 % faster. */
	MEDIC_TRAINING,
	/** «Запасливый»: +1 consumable slot (stage 5). */
	HOARDER,
	/** «Экономный»: the night vision device uses 25 % less (stage 5). */
	THRIFTY,
	/** «Ловкач»: the lock pick works faster (stage 5). */
	NIMBLE_FINGERS,
	/** «Тёмная лошадка»: harder to see in the dark. */
	DARK_HORSE,
	/** «Второе дыхание»: +25 % stamina. */
	SECOND_WIND,
	/** «Без паники»: shorter clouding (stage 9). */
	NO_PANIC,
	/** «Мастер побега»: vaults over obstacles faster. */
	ESCAPE_ARTIST,
	/** «Собиратель»: searches containers faster and quieter (stage 5). */
	SCAVENGER,
	/** «Стальной хребет»: once per trial gets up alone. */
	STEEL_SPINE;

	/** «Санитарная подготовка»: helping up takes this share of the usual time (40 % faster). */
	public static final double MEDIC_TRAINING_TIME = 1 / 1.4;
	/** «Второе дыхание»: the stamina bar lasts this much longer. */
	public static final double SECOND_WIND_STAMINA = 1.25;
	/** «Мастер побега»: a vault takes this share of the usual time. */
	public static final double ESCAPE_ARTIST_VAULT_TIME = 0.75;
	/** «Лёгкий шаг»: crouching and walking steps are this loud (−30 %). */
	public static final double LIGHT_STEP_NOISE = 0.7;
	/** «Крепкие нервы»: the breath can be held this much longer. */
	public static final double STEADY_NERVES_BREATH = 1.5;
	/** «Тёмная лошадка»: in the dark the light factor of visibility is multiplied by this. */
	public static final double DARK_HORSE_DARK = 0.7;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	public String langKey() {
		return "trial.polnoch.habit." + id();
	}

	public static Optional<Habit> byId(String id) {
		return Arrays.stream(values()).filter(habit -> habit.id().equals(id)).findFirst();
	}

	public static List<String> ids() {
		return Arrays.stream(values()).map(Habit::id).toList();
	}
}
