package dev.polnoch.enemy;

import java.util.Locale;

/**
 * What an enemy is doing, the cycle of docs/ROADMAP.md (stage 4): patrol → alert → check → search → chase → lost target →
 * hiding spot search → patrol. The debug overlay names it; players read it from how the enemy moves and sounds.
 */
public enum EnemyState {
	/** Outside a round (summoned by hand) or between rounds: stands where it is. */
	IDLE,
	/** «Патруль»: walks its route and stops at each point to look around. */
	PATROL,
	/** «Настороженность»: a glimpse or a noise stopped it, and it turns to look. */
	ALERT,
	/** «Проверка»: goes to see what it was. */
	INVESTIGATE,
	/** «Поиск»: looks around the area, point by point. */
	SEARCH,
	/** «Погоня»: has spotted someone and runs at them. */
	CHASE,
	/** «Потеря цели»: the target slipped out of sight, it goes where the target was last seen or heard. */
	LOST,
	/** «Обыск укрытий»: checks the hiding spots near where the target vanished. */
	HIDING_SEARCH,
	/** «Гасит свет» (stage 15, a host): goes to the breaker of a lit floor where the players are and pulls it. */
	BREAKER,
	/** «Обход палат» (stage 15, a host): checks the beds of a ward one by one, its lamp under each. */
	ROUND,
	/** «Слушает» (stage 7, «Слухач»): stands still and listens, its hearing sharper than ever. */
	LISTEN,
	/** «Бежит от света» (stage 7, «Ползун»): the light found it, back into the dark, into its duct. */
	FLEE,
	/** «Бросок» (stage 7, «Ползун»): drops from the ceiling or a vent on a player below it. */
	AMBUSH,
	/** «Крадётся» (stage 7, «Шептун»): sneaks up on a player who is alone, takes something and runs. */
	STEAL,
	/** «Раскладывает книги» (stage 17, «Библиотекарша»): stops on her round and leaves a book with a clapper on the floor. */
	SCATTER;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	public String langKey() {
		return "hud.polnoch.enemy.state." + id();
	}

	/**
	 * Already on edge: spots players faster than on patrol. A ward round is as calm as a patrol: its lamp is the danger;
	 * so are listening, fleeing the light and sneaking up on someone (stage 7), and laying out books (stage 17).
	 */
	public boolean alerted() {
		return this != IDLE && this != PATROL && this != ROUND && this != LISTEN && this != FLEE && this != STEAL && this != SCATTER;
	}

	/** Hunting a known target: bursts through doors instead of opening them. A drop on a player (stage 7) is a hunt too. */
	public boolean hunting() {
		return this == CHASE || this == LOST || this == HIDING_SEARCH || this == AMBUSH;
	}

	public static EnemyState byOrdinal(int ordinal) {
		EnemyState[] values = values();
		return values[Math.floorMod(ordinal, values.length)];
	}
}
