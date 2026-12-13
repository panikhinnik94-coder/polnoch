package dev.polnoch.editor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

import dev.polnoch.Polnoch;
import dev.polnoch.enemy.EnemyPaths;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.MapZone;
import dev.polnoch.map.RoomGraph;
import dev.polnoch.stealth.block.HidingBlock;

/**
 * The map validator of the editor (stage 12): checks the markup of a map on its blocks as they stand in the pavilion,
 * with the game's own way finding ({@link EnemyPaths}) — so a point a person put into a wall, a slot on no table or a
 * room nobody gets into is caught before the map is exported. {@code tools/maplib.py} runs the same checks (and the
 * metrics) on the plan when the package is rebuilt.
 *
 * <ul>
 *     <li>spawns: a body stands there, and every spawn is reached from the first through plain doors;</li>
 *     <li>patrol routes: every point is a place to stand, and all points of a route are reached from its first through
 *     plain doors (a patrol is a round trip);</li>
 *     <li>search points, tripwire places and objective slots: reached once the scenario has opened every lock; a slot is
 *     an empty cell over something to lie on, within arm's reach of a place to stand;</li>
 *     <li>hiding spots: an enemy can stand in front of each to look in;</li>
 *     <li>the room graph: every room has a cell somebody reaches (no dead zones), every portal a cell to pass;</li>
 *     <li>the exit zone is reached;</li>
 *     <li>the map is built of the Institute's own blocks (stage 23): a vanilla block is allowed only if the tag
 *     {@code polnoch:map_allowed} lists it (switches, buttons, lecterns, ladders...); each other kind is named once.</li>
 * </ul>
 */
public final class MapValidator {
	/** The most cells a flood of the validator walks (both floors of the corpus are about 9000). */
	static final int REACH_LIMIT = 200_000;
	/** Arm's reach: from the eyes of someone standing in a cell to the middle of a slot. */
	static final double REACH = 3.2;
	/** The vanilla blocks a map may have (stage 23): the rest of it is built of the zone set. */
	public static final TagKey<Block> ALLOWED = TagKey.create(Registries.BLOCK, Polnoch.id("map_allowed"));

	private MapValidator() {
	}

	/**
	 * A problem of the markup.
	 *
	 * @param kind what is wrong: the end of the lang key {@code commands.polnoch.map.problem.<kind>}
	 * @param name what it is about (a route, a slot group, a room)
	 * @param pos  where (relative to the map)
	 */
	public record Problem(String kind, String name, BlockPos pos) {
		public String key() {
			return "commands.polnoch.map.problem." + this.kind;
		}

		@Override
		public String toString() {
			return this.kind + " " + this.name + " at " + this.pos.toShortString();
		}
	}

	/** Every problem of {@code markup} on the map as it stands at {@code origin} in {@code level}. */
	public static List<Problem> validate(ServerLevel level, BlockPos origin, MapTemplate template, MapMarkup markup) {
		List<Problem> problems = new ArrayList<>();
		BlockPos max = origin.offset(template.sizeX() - 1, template.sizeY() - 1, template.sizeZ() - 1);
		EnemyPaths calm = paths(level, origin, max, markup, false);
		EnemyPaths any = paths(level, origin, max, markup, true);

		if (markup.spawns().isEmpty()) {
			problems.add(new Problem("no_spawn", "", BlockPos.ZERO));
			return problems;
		}

		BlockPos first = origin.offset(markup.spawns().getFirst().pos());
		LongOpenHashSet together = calm.reach(first, REACH_LIMIT);
		LongOpenHashSet everyone = any.reach(first, REACH_LIMIT);

		for (MapTemplate.Spawn spawn : markup.spawns()) {
			BlockPos at = origin.offset(spawn.pos());

			if (Double.isNaN(calm.height(at))) {
				problems.add(new Problem("spawn_blocked", "", spawn.pos()));
			} else if (!together.contains(at.asLong())) {
				problems.add(new Problem("spawn_cut_off", "", spawn.pos()));
			}
		}

		for (Map.Entry<String, List<BlockPos>> route : markup.routes().entrySet()) {
			List<BlockPos> points = route.getValue();
			LongOpenHashSet round = calm.reach(origin.offset(points.getFirst()), REACH_LIMIT);

			for (BlockPos point : points) {
				BlockPos at = origin.offset(point);

				if (Double.isNaN(calm.height(at))) {
					problems.add(new Problem("route_point_blocked", route.getKey(), point));
				} else if (!round.contains(at.asLong())) {
					problems.add(new Problem("route_cut", route.getKey(), point));
				}
			}
		}

		for (BlockPos point : markup.searchPoints()) {
			if (!everyone.contains(origin.offset(point).asLong())) {
				problems.add(new Problem("search_point_unreachable", "", point));
			}
		}

		for (Map.Entry<String, List<BlockPos>> group : markup.slots().entrySet()) {
			for (BlockPos slot : group.getValue()) {
				BlockPos at = origin.offset(slot);
				BlockState below = level.getBlockState(at.below());
				VoxelShape floor = below.getCollisionShape(level, at.below());

				if (!level.getBlockState(at).isAir()) {
					problems.add(new Problem("slot_not_empty", group.getKey(), slot));
				} else if (floor.isEmpty() || floor.max(Direction.Axis.Y) < 0.9) {
					problems.add(new Problem("slot_no_floor", group.getKey(), slot));
				} else if (!withinReach(everyone, at)) {
					problems.add(new Problem("slot_unreachable", group.getKey(), slot));
				}
			}
		}

		for (List<BlockPos> line : markup.tripwires()) {
			for (BlockPos cell : line) {
				BlockPos at = origin.offset(cell);

				if (!level.getBlockState(at).isAir() || !everyone.contains(at.asLong())) {
					problems.add(new Problem("tripwire_blocked", "", cell));
					break;
				}
			}
		}

		Set<Block> vanilla = new HashSet<>();

		for (int y = 0; y < template.sizeY(); y++) {
			for (int z = 0; z < template.sizeZ(); z++) {
				for (int x = 0; x < template.sizeX(); x++) {
					BlockPos at = origin.offset(x, y, z);
					BlockState state = level.getBlockState(at);

					if (!state.isAir() && !state.is(ALLOWED) && vanilla.add(state.getBlock())) {
						Identifier id = BuiltInRegistries.BLOCK.getKey(state.getBlock());

						if ("minecraft".equals(id.getNamespace())) {
							problems.add(new Problem("vanilla_block", id.toString(), new BlockPos(x, y, z)));
						}
					}

					if (state.getBlock() instanceof HidingBlock hiding && hiding.spot(state, at).equals(at)) {
						BlockPos front = at.relative(hiding.front(state));

						if (!everyone.contains(front.asLong())) {
							problems.add(new Problem("hiding_blocked", "", new BlockPos(x, y, z)));
						}
					}
				}
			}
		}

		template.exit().flatMap(exit -> Optional.ofNullable(markup.zones().get(exit))).ifPresent(exit -> {
			if (!anyIn(everyone, origin, exit)) {
				problems.add(new Problem("exit_unreachable", exit.id(), exit.min()));
			}
		});
		RoomGraph rooms = template.rooms();

		for (RoomGraph.Area area : rooms.areas()) {
			if (!anyIn(everyone, origin, new MapZone(area.room(), area.min(), area.max()))) {
				problems.add(new Problem("room_dead", area.room(), area.min()));
			}
		}

		for (RoomGraph.Portal portal : rooms.portals()) {
			boolean open = portal.cells().stream().anyMatch(cell -> everyone.contains(origin.offset(cell).asLong()));

			if (!open) {
				problems.add(new Problem("portal_blocked", rooms.areas().get(portal.areas().getFirst()).room(), portal.cells().getFirst()));
			}
		}

		return problems;
	}

	/** A way finder over the map's box, its ducts closed; {@code any}: every door is a way, whatever its lock. */
	private static EnemyPaths paths(ServerLevel level, BlockPos origin, BlockPos max, MapMarkup markup, boolean any) {
		List<MapZone> ducts = new ArrayList<>(markup.forbidden().values());
		return new EnemyPaths(level, new EnemyPaths.Rules() {
			@Override
			public boolean opensDoors() {
				return true;
			}

			@Override
			public boolean breaksBoards() {
				return any;
			}

			@Override
			public boolean forbidden(BlockPos pos) {
				for (MapZone duct : ducts) {
					BlockPos min = origin.offset(duct.min());
					BlockPos top = origin.offset(duct.max());

					if (pos.getX() >= min.getX() && pos.getX() <= top.getX() && pos.getY() >= min.getY() && pos.getY() <= top.getY()
							&& pos.getZ() >= min.getZ() && pos.getZ() <= top.getZ()) {
						return true;
					}
				}

				return false;
			}

			@Override
			public boolean inside(BlockPos pos) {
				return pos.getX() >= origin.getX() && pos.getX() <= max.getX() && pos.getY() >= origin.getY() && pos.getY() <= max.getY()
						&& pos.getZ() >= origin.getZ() && pos.getZ() <= max.getZ();
			}

			@Override
			public boolean anyLock() {
				return any;
			}
		});
	}

	/** Whether someone standing in one of the reached cells reaches the middle of the block {@code at}. */
	private static boolean withinReach(LongOpenHashSet reached, BlockPos at) {
		for (int dx = -4; dx <= 4; dx++) {
			for (int dz = -4; dz <= 4; dz++) {
				for (int dy = -4; dy <= 2; dy++) {
					BlockPos cell = at.offset(dx, dy, dz);

					if (reached.contains(cell.asLong())) {
						double h = dy + 1.6 - 0.5;

						if (dx * dx + dz * dz + h * h <= REACH * REACH) {
							return true;
						}
					}
				}
			}
		}

		return false;
	}

	/** Whether a reached cell lies in the zone. */
	private static boolean anyIn(LongOpenHashSet reached, BlockPos origin, MapZone zone) {
		BlockPos min = origin.offset(zone.min());
		BlockPos max = origin.offset(zone.max());

		for (int y = min.getY(); y <= max.getY(); y++) {
			for (int z = min.getZ(); z <= max.getZ(); z++) {
				for (int x = min.getX(); x <= max.getX(); x++) {
					if (reached.contains(BlockPos.asLong(x, y, z))) {
						return true;
					}
				}
			}
		}

		return false;
	}
}
