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
	LOCKED;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	@Override
	public String getSerializedName() {
		return id();
	}
}
