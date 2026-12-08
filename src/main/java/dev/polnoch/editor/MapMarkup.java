package dev.polnoch.editor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.core.BlockPos;

import dev.polnoch.map.MapObject;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.MapZone;

/**
 * The markup of a map in the editor (stage 12): what a person changes with the marker — spawns, search points, objective
 * slots, patrol routes, tripwire places — and what the package carries over unchanged (objects, zones, forbidden zones).
 * Positions are relative to the map's minimum corner, as in the package. {@link #toJson} writes it over the markup the
 * package was read with, so that the export keeps every section the editor does not know (the room graph, light, reverb).
 */
public final class MapMarkup {
	private final List<MapTemplate.Spawn> spawns;
	private final List<BlockPos> searchPoints;
	private final Map<String, List<BlockPos>> slots = new LinkedHashMap<>();
	private final Map<String, List<BlockPos>> routes = new LinkedHashMap<>();
	private final List<List<BlockPos>> tripwires = new ArrayList<>();
	private final Map<String, MapObject> objects;
	private final Map<String, MapZone> zones;
	private final Map<String, MapZone> forbidden;

	/** What a removal took away: the kind of markup and its name (the group of a slot, the route of a point). */
	public record Removed(String kind, String name, BlockPos pos) {
	}

	public MapMarkup(MapTemplate template) {
		this.spawns = new ArrayList<>(template.spawns());
		this.searchPoints = new ArrayList<>(template.searchPoints());
		template.slots().forEach((group, positions) -> this.slots.put(group, new ArrayList<>(positions)));
		template.routes().forEach((name, points) -> this.routes.put(name, new ArrayList<>(points)));
		template.tripwires().forEach(line -> this.tripwires.add(new ArrayList<>(line)));
		this.objects = new LinkedHashMap<>(template.objects());
		this.zones = new LinkedHashMap<>(template.zones());
		this.forbidden = new LinkedHashMap<>(template.forbidden());
	}

	public List<MapTemplate.Spawn> spawns() {
		return this.spawns;
	}

	public List<BlockPos> searchPoints() {
		return this.searchPoints;
	}

	public Map<String, List<BlockPos>> slots() {
		return this.slots;
	}

	public Map<String, List<BlockPos>> routes() {
		return this.routes;
	}

	public List<List<BlockPos>> tripwires() {
		return this.tripwires;
	}

	public Map<String, MapObject> objects() {
		return this.objects;
	}

	public Map<String, MapZone> zones() {
		return this.zones;
	}

	public Map<String, MapZone> forbidden() {
		return this.forbidden;
	}

	// --- Changes ------------------------------------------------------------------------------------------------

	public void addSpawn(BlockPos pos, float yaw) {
		this.spawns.add(new MapTemplate.Spawn(pos, yaw));
	}

	public void addSearchPoint(BlockPos pos) {
		if (!this.searchPoints.contains(pos)) {
			this.searchPoints.add(pos);
		}
	}

	public void addSlot(String group, BlockPos pos) {
		List<BlockPos> positions = this.slots.computeIfAbsent(group, key -> new ArrayList<>());

		if (!positions.contains(pos)) {
			positions.add(pos);
		}
	}

	/** Adds a point to the end of a route (a new route if there is none); the number of its points. */
	public int addRoutePoint(String route, BlockPos pos) {
		List<BlockPos> points = this.routes.computeIfAbsent(route, key -> new ArrayList<>());
		points.add(pos);
		return points.size();
	}

	/** Takes the last point off a route; empty when the route has none (a route without points goes). */
	public Optional<BlockPos> undoRoutePoint(String route) {
		List<BlockPos> points = this.routes.get(route);

		if (points == null || points.isEmpty()) {
			return Optional.empty();
		}

		BlockPos last = points.removeLast();

		if (points.isEmpty()) {
			this.routes.remove(route);
		}

		return Optional.of(last);
	}

	/** Removes a route; whether there was one. */
	public boolean clearRoute(String route) {
		return this.routes.remove(route) != null;
	}

	/**
	 * Removes the markup point nearest to {@code pos} within {@code radius} blocks — a spawn, a search point, a slot, a
	 * point of a route or a whole tripwire place; of points as near, the first in that order.
	 */
	public Optional<Removed> removeNear(BlockPos pos, double radius) {
		double best = radius * radius + 1e-6;
		Runnable remove = null;
		Removed removed = null;

		for (MapTemplate.Spawn spawn : this.spawns) {
			double d = spawn.pos().distSqr(pos);

			if (d < best) {
				best = d;
				remove = () -> this.spawns.remove(spawn);
				removed = new Removed("spawn", "", spawn.pos());
			}
		}

		for (BlockPos point : this.searchPoints) {
			double d = point.distSqr(pos);

			if (d < best) {
				best = d;
				remove = () -> this.searchPoints.remove(point);
				removed = new Removed("search_point", "", point);
			}
		}

		for (Map.Entry<String, List<BlockPos>> group : this.slots.entrySet()) {
			for (BlockPos slot : group.getValue()) {
				double d = slot.distSqr(pos);

				if (d < best) {
					best = d;
					remove = () -> group.getValue().remove(slot);
					removed = new Removed("slot", group.getKey(), slot);
				}
			}
		}

		for (Map.Entry<String, List<BlockPos>> route : this.routes.entrySet()) {
			for (int i = 0; i < route.getValue().size(); i++) {
				BlockPos point = route.getValue().get(i);
				double d = point.distSqr(pos);

				if (d < best) {
					best = d;
					int index = i;
					remove = () -> route.getValue().remove(index);
					removed = new Removed("route", route.getKey(), point);
				}
			}
		}

		for (List<BlockPos> line : this.tripwires) {
			for (BlockPos cell : line) {
				double d = cell.distSqr(pos);

				if (d < best) {
					best = d;
					remove = () -> this.tripwires.remove(line);
					removed = new Removed("tripwire", "", cell);
				}
			}
		}

		if (remove == null) {
			return Optional.empty();
		}

		remove.run();
		this.slots.values().removeIf(List::isEmpty);
		this.routes.values().removeIf(List::isEmpty);
		return Optional.of(removed);
	}

	// --- The package ----------------------------------------------------------------------------------------------

	/** The markup of a package: {@code base} (the markup the map was read with) with every section the editor changes written over. */
	public JsonObject toJson(JsonObject base) {
		JsonObject json = base.deepCopy();
		JsonArray spawns = new JsonArray();

		for (MapTemplate.Spawn spawn : this.spawns) {
			JsonArray entry = position(spawn.pos());
			entry.add(spawn.yaw());
			spawns.add(entry);
		}

		json.add("spawns", spawns);
		JsonArray objects = new JsonArray();

		for (MapObject object : this.objects.values()) {
			JsonObject entry = new JsonObject();
			entry.addProperty("id", object.id());
			entry.add("pos", position(object.pos()));
			object.label().ifPresent(label -> entry.addProperty("label", label));
			objects.add(entry);
		}

		json.add("objects", objects);
		JsonObject slots = new JsonObject();
		this.slots.forEach((group, positions) -> slots.add(group, positions(positions)));
		json.add("slots", slots);
		JsonObject zones = new JsonObject();
		this.zones.forEach((id, zone) -> zones.add(id, box(zone)));
		json.add("zones", zones);
		JsonObject routes = new JsonObject();
		this.routes.forEach((name, points) -> routes.add(name, positions(points)));
		json.add("routes", routes);
		json.add("search_points", positions(this.searchPoints));
		JsonObject forbidden = new JsonObject();
		this.forbidden.forEach((id, zone) -> forbidden.add(id, box(zone)));
		json.add("forbidden", forbidden);
		JsonArray tripwires = new JsonArray();
		this.tripwires.forEach(line -> tripwires.add(positions(line)));
		json.add("tripwires", tripwires);
		return json;
	}

	private static JsonArray position(BlockPos pos) {
		JsonArray array = new JsonArray();
		array.add(pos.getX());
		array.add(pos.getY());
		array.add(pos.getZ());
		return array;
	}

	private static JsonArray positions(List<BlockPos> positions) {
		JsonArray array = new JsonArray();
		positions.forEach(pos -> array.add(position(pos)));
		return array;
	}

	private static JsonArray box(MapZone zone) {
		JsonArray array = position(zone.min());
		array.add(zone.max().getX());
		array.add(zone.max().getY());
		array.add(zone.max().getZ());
		return array;
	}
}
