package dev.polnoch.trial.script;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;

import dev.polnoch.map.MapZone;
import dev.polnoch.trial.Round;

/**
 * Trigger zones: posts {@code zone_entered} and {@code zone_left} when a player in play crosses the border
 * of a map zone.
 */
public final class ZoneTracker {
	private final Round round;
	private final Map<String, AABB> boxes = new LinkedHashMap<>();
	private final Map<UUID, Set<String>> inside = new HashMap<>();

	public ZoneTracker(Round round) {
		this.round = round;
	}

	/** Called when the map is in place: zones get their world boxes. */
	public void setUp() {
		this.boxes.clear();

		for (MapZone zone : this.round.map().zones().values()) {
			this.boxes.put(zone.id(), this.round.zoneBox(zone.id()));
		}
	}

	public void tick() {
		for (ServerPlayer player : this.round.playersInPlay()) {
			Set<String> now = new LinkedHashSet<>();

			for (Map.Entry<String, AABB> zone : this.boxes.entrySet()) {
				if (zone.getValue().contains(player.position())) {
					now.add(zone.getKey());
				}
			}

			Set<String> before = this.inside.getOrDefault(player.getUUID(), Set.of());

			for (String zone : now) {
				if (!before.contains(zone)) {
					this.round.post(TrialEvent.of(EventKind.ZONE_ENTERED, zone, player.getUUID()));
				}
			}

			for (String zone : before) {
				if (!now.contains(zone)) {
					this.round.post(TrialEvent.of(EventKind.ZONE_LEFT, zone, player.getUUID()));
				}
			}

			this.inside.put(player.getUUID(), now);
		}
	}

	/** The player is no longer tracked (left, dropped out); entering again counts as entering. */
	public void forget(UUID player) {
		this.inside.remove(player);
	}

	public Set<String> zonesOf(UUID player) {
		return Set.copyOf(this.inside.getOrDefault(player, Set.of()));
	}
}
