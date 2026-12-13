package dev.polnoch.institute;

import java.util.Locale;

import net.minecraft.util.StringRepresentable;

/**
 * Which metre of a two-coloured wall a block is (stage 23): {@link #LOW} — paint and the baseboard at the floor,
 * {@link #BAND} — paint up to 1.5 m, the dark border line and whitewash over it, {@link #HIGH} — whitewash.
 */
public enum WallPart implements StringRepresentable {
	LOW,
	BAND,
	HIGH;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	@Override
	public String getSerializedName() {
		return id();
	}

	/** The part over this one. */
	public WallPart above() {
		return this == LOW ? BAND : HIGH;
	}
}
