package dev.polnoch.trial.script;

import java.util.Locale;

import com.mojang.serialization.Codec;

import dev.polnoch.data.PolnochCodecs;

/**
 * Kinds of round events. Every {@link TrialEvent} has a kind and an id; triggers in the trial JSON
 * match on both: {@code {"event": "zone_entered", "id": "storage"}}.
 */
public enum EventKind {
	/** The round state changed; id = the new state ({@code "playing"}). */
	STATE_CHANGED,
	/** id = stage id. */
	STAGE_STARTED,
	/** id = stage id. */
	STAGE_COMPLETED,
	/** A task became available; id = task id. */
	TASK_ACTIVATED,
	/** id = task id. */
	TASK_COMPLETED,
	/** A player used a map object; id = object id. */
	OBJECT_USED,
	/** A player entered a zone; id = zone id. */
	ZONE_ENTERED,
	/** id = zone id. */
	ZONE_LEFT,
	/** id = timer id. */
	TIMER_FIRED,
	/** A player's role changed; id = the new role ({@code "out"}). */
	ROLE_CHANGED,
	/** A director scene ended; id = scene id. */
	SCENE_FINISHED,
	/** A player disconnected mid-round; id = player name. */
	PLAYER_LEFT,
	/** A player came back mid-round; id = player name. */
	PLAYER_REJOINED,
	/** Something made a noise; id = the kind of noise ({@code "door_slam"}); at the noise. */
	NOISE,
	/** An enemy changed its state (stage 22); id = the new state ({@code "chase"}); at the enemy. */
	ENEMY_STATE,
	/** An enemy spotted a player it was not hunting — a detection of the rating (stage 22); id = the enemy's kind; at the player. */
	DETECTED,
	/** An enemy grabbed a player (stage 22); id = the enemy's kind; at the player. */
	GRABBED,
	/** A grabbed player broke free (stage 22); id = the enemy's kind; at the player. */
	BROKE_FREE,
	/** An enemy threw the player it held (stage 22); id = the enemy's kind; at the player. */
	THROWN,
	/** An enemy's hit landed on a player (stage 22); id = the enemy's kind; at the player. */
	HIT,
	/** An unconscious player got up (stage 22); id = {@code "teammate"} who helped, or {@code "self"} («Стальной хребет»); at the player. */
	REVIVED,
	/** A player used their module (stage 22); id = the module ({@code "polnoch:spark"}); at the player. */
	MODULE_USED,
	/** A power section got its light (stage 15): its fuse went in, or its breaker was pushed up; id = the section. */
	POWER_ON,
	/** A power section went dark (stage 15): its breaker was pulled — by a player or by Доктор Шелест (then the event
	 * has his entity) — or the script cut it; id = the section. */
	POWER_OFF,
	/** «Шептун» took something from a player (stage 7); id = the enemy's kind; at the player. */
	STOLEN,
	/** A trap caught or went off at a player (stage 7); id = the trap ({@code "bear_trap"}, {@code "doll"}...); at the trap. */
	TRAP,
	/** A player cut, freed or silenced a trap (stage 7); id = the trap; at the trap. */
	TRAP_DISARMED,
	/** A fuse was knocked out of a camera panel (stage 7): its cameras go dark; id = the panel object. */
	CAMERA_OFF,
	/** The threat director changed its phase (stage 7); id = {@code build_up}, {@code peak} or {@code relax}. */
	THREAT_PHASE,
	/** «Диктор» spoke on the air (stage 7); id = what about ({@code lull}, {@code peak}...). */
	ON_AIR,
	/** v0.5.1: a lift of the trial shut its doors and left; id = the cabin it left ({@code lift_top}). */
	LIFT_DEPARTED,
	/** v0.5.1: a lift came to its other cabin and opened its door; id = that cabin ({@code lift_bottom}). */
	LIFT_ARRIVED;

	public static final Codec<EventKind> CODEC = PolnochCodecs.enumCodec(EventKind.class, EventKind::id);

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}
}
