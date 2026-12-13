package dev.polnoch.institute;

import java.util.Locale;

import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.material.MapColor;

/** The oil paint of a two-coloured wall (stage 23): each zone of a map has its own, so the team knows where it is. */
public enum Paint implements StringRepresentable {
	GREEN(MapColor.COLOR_GREEN),
	OCHRE(MapColor.TERRACOTTA_YELLOW),
	BLUE(MapColor.COLOR_LIGHT_BLUE),
	GRAY(MapColor.COLOR_GRAY);

	private final MapColor mapColor;

	Paint(MapColor mapColor) {
		this.mapColor = mapColor;
	}

	public MapColor mapColor() {
		return this.mapColor;
	}

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	@Override
	public String getSerializedName() {
		return id();
	}
}
