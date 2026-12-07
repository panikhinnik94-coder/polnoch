package dev.polnoch.door;

import java.util.Locale;

import net.minecraft.util.StringRepresentable;

/** What holds a door shut (block state property {@code lock} of {@link InstituteDoorBlock}). */
public enum DoorLock implements StringRepresentable {
	/** Not locked. */
	NONE,
	/** A card reader: hold a key card to it. */
	KEYCARD,
	/** Boarded up: tear the boards off (long and loud). */
	BOARDED,
	/** Sealed: only the trial's script opens it (the exit). */
	SEALED,
	/** A mechanical lock (stage 5): opened with a lock pick and its little game. */
	LOCKED,
	/**
	 * A lock on one side of the door only: a short cut back. It is picked like {@link #LOCKED}, but only from the side
	 * the door faces (where the lock hangs); from the other side the door is just shut. A map hangs these so that a lock
	 * pick opens a way back to where the team has been, never a way forward past a task.
	 */
	BOLTED;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	@Override
	public String getSerializedName() {
		return id();
	}
}
