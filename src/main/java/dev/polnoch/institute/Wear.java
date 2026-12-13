package dev.polnoch.institute;

import java.util.Locale;

import net.minecraft.util.StringRepresentable;

/**
 * How worn a surface of the Institute is (stage 23, block state property {@code wear}): the map sets it by its rules —
 * dirtier by the doors, damp in the morgue, chipped tiles in the operating block (tools/maplib.py, {@code dress}).
 */
public enum Wear implements StringRepresentable {
	INTACT,
	WORN,
	RUINED;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	@Override
	public String getSerializedName() {
		return id();
	}
}
