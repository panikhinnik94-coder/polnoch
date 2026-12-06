package dev.polnoch.player;

import java.util.Locale;

import com.mojang.serialization.Codec;

import dev.polnoch.data.PolnochCodecs;

/**
 * Numbers of a player that habits change (stage 5, «Привычки как система модификаторов чисел»). A habit file lists
 * modifiers of these stats; {@link Stats} adds them up for a player. A multiplied stat starts at 1 (the balance number
 * as it is), an added stat at 0 (nothing extra).
 */
public enum Stat {
	/** How long a full stamina bar lasts while sprinting («Второе дыхание»). */
	SPRINT_TIME(false),
	/** Radius of crouching and walking footsteps («Лёгкий шаг»). */
	STEP_NOISE(false),
	/** How long the breath can be held («Крепкие нервы»). */
	BREATH_TIME(false),
	/** How long helping a teammate up takes («Санитарная подготовка»). */
	REVIVE_TIME(false),
	/** How long a vault takes («Мастер побега»). */
	VAULT_TIME(false),
	/** The light factor of visibility in the dark («Тёмная лошадка»). */
	DARK_VISIBILITY(false),
	/** How fast the night vision device drains its battery («Экономный»). */
	NIGHT_VISION_DRAIN(false),
	/** How wide the zone of a pin is in the lock pick's game («Ловкач»). */
	LOCKPICK_ZONE(false),
	/** How long searching a container takes («Собиратель»). */
	SEARCH_TIME(false),
	/** How loud searching a container is («Собиратель»). */
	SEARCH_NOISE(false),
	/** How long clouding lasts («Без паники»). */
	CLOUDING_TIME(false),
	/** Extra consumable slots («Запасливый»). */
	CONSUMABLE_SLOTS(true),
	/** Times per trial the player gets up alone («Стальной хребет»). */
	SELF_REVIVES(true);

	public static final Codec<Stat> CODEC = PolnochCodecs.enumCodec(Stat.class, Stat::id);

	private final boolean added;

	Stat(boolean added) {
		this.added = added;
	}

	/** Whether modifiers add to this stat (it starts at 0); otherwise they multiply it (it starts at 1). */
	public boolean added() {
		return this.added;
	}

	public double base() {
		return this.added ? 0.0 : 1.0;
	}

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}
}
