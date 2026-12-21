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
	CRANK,
	/**
	 * Haul a load from its heaps to an object one at a time (stage 16: coal by the bucket into the firebox of a boiler).
	 * Fields: objects (the heaps), object (where it goes), item (what one carries), count (how many loads).
	 */
	HAUL,
	/**
	 * A crane brings heavy loads to their places (stage 16: the flasks of the mould into the pit): one player hooks a load,
	 * another drives the crane from its console. Fields: slots (where the loads lie, chosen by the seed), count, object
	 * (the console), objects (the places, one for each load), block (what a load is), seconds (one load's way with
	 * {@code players}), players (2 by default).
	 */
	CRANE,
	/**
	 * Pull a lever while its signal lamp is lit (stage 16: the pour of the cupola). Fields: object (the lever), objects
	 * (the lamps), seconds (how long a lamp stays lit), count (good pulls needed).
	 */
	SIGNAL,
	/**
	 * Find cards in a catalogue by the shelf marks of slips (stage 17): the slips lie at slots chosen by the seed, each has a
	 * year (it finds the cabinet) and a letter (it finds the drawer). Fields: slots, count (slips and cards), item (what a slip
	 * looks like), objects (the drawers, {@code drawer_<cabinet>_<letters>}).
	 */
	CATALOG,
	/**
	 * Take the files the cards name out of the mobile stacks (stage 17): each stands in an aisle that is shut until somebody
	 * turns the wheel of a carriage. Fields: item, count.
	 */
	SHELVES,
	/**
	 * Send what the team carries by the pneumatic post (stage 17), a capsule at a time: after each the line gathers pressure
	 * again. Fields: objects (the stations), item, count, seconds (the pressure).
	 */
	POST;

	public static final Codec<TaskType> CODEC = PolnochCodecs.enumCodec(TaskType.class, TaskType::id);

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}
}
