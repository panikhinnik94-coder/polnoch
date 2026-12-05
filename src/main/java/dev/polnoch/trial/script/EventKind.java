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
	/** Something made a noise; id = the kind of noise ({@code "door_slam"}). */
	NOISE;

	public static final Codec<EventKind> CODEC = PolnochCodecs.enumCodec(EventKind.class, EventKind::id);

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}
}
