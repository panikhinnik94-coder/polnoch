package dev.polnoch.objective;

import java.util.Locale;

import com.mojang.serialization.Codec;

import dev.polnoch.data.PolnochCodecs;

/** Kinds of trial tasks. The JSON id is the lowercase name: {@code "carry_together"}. */
public enum TaskType {
	/** Use an object once: a switch, a valve. Fields: object. */
	INTERACT,
	/** Pick up items that appear at slots chosen by the round seed. Fields: slots, count, item, block. */
	COLLECT,
	/** Bring items to an object. Fields: object, item, count. */
	DELIVER,
	/** Two players lift a heavy object together and carry it into a zone. Fields: object, zone, players. */
	CARRY_TOGETHER,
	/** Stay in a zone for some time. Fields: zone, seconds, players. */
	HOLD_ZONE,
	/** Press buttons in the order written in a note; the order comes from the round seed. Fields: objects, hint, count. */
	PUZZLE,
	/** Reach the exit zone; done when every player still in play has escaped. Fields: zone. */
	ESCAPE,
	/**
	 * Turn a winch together (stage 15): hold the use button on the object while every player on their feet is inside the
	 * zone. Fields: object, zone, seconds (with {@code players} turning it), players (2 by default).
	 */
	CRANK;

	public static final Codec<TaskType> CODEC = PolnochCodecs.enumCodec(TaskType.class, TaskType::id);

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}
}
