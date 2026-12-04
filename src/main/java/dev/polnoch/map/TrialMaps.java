package dev.polnoch.map;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import net.minecraft.resources.Identifier;

/**
 * Maps known to the mod. At stage 1 every map is built by code (Полигон-0); stage 12 adds map packages
 * loaded from files. Templates are built once, on first use, and shared by all rounds.
 */
public final class TrialMaps {
	private static final Map<Identifier, Supplier<MapTemplate>> SOURCES = new LinkedHashMap<>();
	private static final Map<Identifier, MapTemplate> BUILT = new ConcurrentHashMap<>();

	static {
		register(PolygonZero.ID, PolygonZero::build);
	}

	private TrialMaps() {
	}

	public static synchronized void register(Identifier id, Supplier<MapTemplate> source) {
		if (SOURCES.putIfAbsent(id, source) != null) {
			throw new IllegalArgumentException("map " + id + " is already registered");
		}
	}

	public static synchronized Set<Identifier> ids() {
		return Collections.unmodifiableSet(new LinkedHashSet<>(SOURCES.keySet()));
	}

	/** The map, built on first use. Empty when no map has this id. */
	public static Optional<MapTemplate> get(Identifier id) {
		Supplier<MapTemplate> source;

		synchronized (TrialMaps.class) {
			source = SOURCES.get(id);
		}

		if (source == null) {
			return Optional.empty();
		}

		return Optional.of(BUILT.computeIfAbsent(id, key -> source.get()));
	}
}
