package dev.polnoch.institute;

import java.util.Locale;

import net.minecraft.util.StringRepresentable;

/** The lower or the upper block of something two blocks high (a window, a shelf, a cabinet, a screen). */
public enum Tier implements StringRepresentable {
	LOWER,
	UPPER;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	@Override
	public String getSerializedName() {
		return id();
	}
}
