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
 * Maps known to the mod. Since stage 12 every map is a map package that {@code tools/gen_maps.py} writes ({@link
 * MapPackage}): Полигон-0, the wing, the block, the annex the generator makes, the hospital and «Зверинец» of stage 7.
 * Templates are built once, on first use,
 * and shared by all rounds.
 */
public final class TrialMaps {
	private static final Map<Identifier, Supplier<MapTemplate>> SOURCES = new LinkedHashMap<>();
	private static final Map<Identifier, MapTemplate> BUILT = new ConcurrentHashMap<>();

	static {
		register(PolygonZero.ID, PolygonZero::build);
		register(WhiteWing.ID, WhiteWing::build);
		register(WhiteBlock.ID, WhiteBlock::build);
		register(WhiteAnnex.ID, WhiteAnnex::build);
		register(WhiteHospital.ID, WhiteHospital::build);
		register(RustFoundry.ID, RustFoundry::build);
		register(SilenceArchive.ID, SilenceArchive::build);
		register(Menagerie.ID, Menagerie::build);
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
