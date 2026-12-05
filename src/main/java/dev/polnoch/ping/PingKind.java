package dev.polnoch.ping;

import java.util.Locale;

/** Kinds of team marks: the server tells them apart by what the player looked at. */
public enum PingKind {
	/** A place: "here", "go there". */
	POINT,
	/** A creature that is not a teammate: "enemy!". Follows it. */
	ENEMY,
	/** A pickup, a key item, an objective object or a dropped item: "item here". */
	ITEM;

	public String id() {
		return this.name().toLowerCase(Locale.ROOT);
	}

	public String langKey() {
		return "hud.polnoch.ping." + id();
	}

	public static PingKind byOrdinal(int ordinal) {
		PingKind[] values = values();
		return ordinal >= 0 && ordinal < values.length ? values[ordinal] : POINT;
	}
}
