package dev.polnoch.enemy;

import java.util.Locale;

/** What an enemy is busy with right now, inside its state (for the debug overlay and for tests). */
public enum EnemyActivity {
	/** Walking, standing, nothing special. */
	NONE,
	/** Standing and turning the head from side to side. */
	LOOK_AROUND,
	/** Opening a closed door by hand. */
	OPEN_DOOR,
	/** Tearing the boards off a boarded door. */
	BREAK_DOOR,
	/** The swing before a hit or a grab lands. */
	WINDUP,
	/** Holding a grabbed player. */
	GRAB,
	/** Stunned: a grabbed player broke free, «Искра», a shocker (stage 5). */
	STUNNED,
	/** Looking into a hiding spot. */
	CHECK_SPOT,
	/** Held by a snare of «Капкан» (stage 5). */
	TRAPPED,
	/** Pulling a breaker (stage 15). */
	SWITCH,
	/** Shoving a gurney out of its way (stage 15). */
	SHOVE,
	/** Standing still and listening (stage 7, «Слухач»). */
	LISTEN,
	/** Smashing a locker or a crate open (stage 7, «Громила»). */
	SMASH,
	/** Dragging a player into its duct (stage 7, «Ползун»). */
	DRAG,
	/** Taking a battery or a thing from a player (stage 7, «Шептун»). */
	STEAL,
	/** Leaving a book on the floor (stage 17, «Библиотекарша»). */
	SCATTER;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	public String langKey() {
		return "hud.polnoch.enemy.activity." + id();
	}

	public static EnemyActivity byOrdinal(int ordinal) {
		EnemyActivity[] values = values();
		return values[Math.floorMod(ordinal, values.length)];
	}
}
