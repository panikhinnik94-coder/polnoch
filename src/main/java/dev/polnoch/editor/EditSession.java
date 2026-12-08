package dev.polnoch.editor;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import dev.polnoch.door.InstituteDoorBlock;
import dev.polnoch.map.MapPackage;
import dev.polnoch.map.MapTemplate;
import dev.polnoch.map.MapZone;
import dev.polnoch.map.RoomGraph;
import dev.polnoch.net.MapMarkupPayload;
import dev.polnoch.trial.instance.BlockPlacer;
import dev.polnoch.trial.instance.TrialInstance;

/**
 * One person editing one map (stage 12): the map stands in a pavilion of its own, the person walks it in creative mode
 * with the marker and changes its markup ({@link MapMarkup}); the blocks are the pavilion's, so whatever is built there is
 * exported too.
 */
public final class EditSession {
	private final UUID player;
	private final MapTemplate template;
	private final MapMarkup markup;
	private final TrialInstance instance;
	private final BlockPlacer placer;
	private boolean ready;
	private Tool tool = Tool.POINT;
	private String toolName = "";
	private List<MapValidator.Problem> problems = List.of();

	/** What a right click with the marker does. */
	public enum Tool {
		/** A search point. */
		POINT("point"),
		SPAWN("spawn"),
		/** A slot of the tool's group. */
		SLOT("slot"),
		/** The next point of the tool's route. */
		ROUTE("route"),
		/** Takes away the markup point nearest to the click. */
		REMOVE("remove");

		private final String id;

		Tool(String id) {
			this.id = id;
		}

		public String id() {
			return this.id;
		}
	}

	EditSession(UUID player, MapTemplate template, TrialInstance instance) {
		this.player = player;
		this.template = template;
		this.markup = new MapMarkup(template);
		this.instance = instance;
		this.placer = instance.startPlacing(template);
	}

	public UUID player() {
		return this.player;
	}

	public MapTemplate template() {
		return this.template;
	}

	public MapMarkup markup() {
		return this.markup;
	}

	public TrialInstance instance() {
		return this.instance;
	}

	public ServerLevel level() {
		return this.instance.level();
	}

	/** The world position of the map's minimum corner. */
	public BlockPos origin() {
		return this.instance.origin();
	}

	public boolean ready() {
		return this.ready;
	}

	public Tool tool() {
		return this.tool;
	}

	public String toolName() {
		return this.toolName;
	}

	public void setTool(Tool tool, String name) {
		this.tool = tool;
		this.toolName = name == null ? "" : name;
	}

	public List<MapValidator.Problem> problems() {
		return this.problems;
	}

	/** Places the map in its pavilion a slice at a time; true when it stands. */
	boolean place(long budgetNanos, boolean instant) {
		if (this.ready) {
			return true;
		}

		if (instant) {
			this.placer.runToCompletion();
		} else {
			this.placer.tick(budgetNanos);
		}

		if (this.placer.isDone()) {
			this.instance.placementDone();
			this.ready = true;
		}

		return this.ready;
	}

	/** Map-relative position of a world position. */
	public BlockPos relative(BlockPos world) {
		return world.subtract(origin());
	}

	public boolean insideMap(BlockPos relative) {
		return relative.getX() >= 0 && relative.getY() >= 0 && relative.getZ() >= 0 && relative.getX() < this.template.sizeX()
				&& relative.getY() < this.template.sizeY() && relative.getZ() < this.template.sizeZ();
	}

	/** Runs the validator on the markup and the blocks as they stand; the problems are kept for the overlay. */
	public List<MapValidator.Problem> validate() {
		this.problems = MapValidator.validate(level(), origin(), this.template, this.markup);
		return this.problems;
	}

	/** Problems shown in the overlay are forgotten when the markup changes (the next validation finds them again). */
	void changed() {
		this.problems = List.of();
	}

	// --- Export ------------------------------------------------------------------------------------------------

	/**
	 * Writes the map as it stands into {@code folder}: the markup over the package's own (the room graph and the rest
	 * carried over) and the blocks of the pavilion — doors, lockers and boxes shut as the map has them, a state the
	 * package knew written as the package wrote it.
	 */
	public void export(Path folder) throws IOException {
		JsonObject meta = this.markup.toJson(this.template.meta());
		meta.addProperty("format", MapPackage.FORMAT);
		meta.addProperty("id", this.template.id().toString());
		JsonArray size = new JsonArray();
		size.add(this.template.sizeX());
		size.add(this.template.sizeY());
		size.add(this.template.sizeZ());
		meta.add("size", size);
		ServerLevel level = level();
		BlockPos origin = origin();
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		MapPackage.write(folder, meta, this.template.sizeX(), this.template.sizeY(), this.template.sizeZ(), (x, y, z) -> {
			BlockState state = asPlanned(level.getBlockState(cursor.set(origin.getX() + x, origin.getY() + y, origin.getZ() + z)),
					this.template.getState(x, y, z));
			return this.template.nameOf(state).orElseGet(() -> BlockStateParser.serialize(state));
		});
	}

	/**
	 * What the package gets for a cell: the map's own state when the cell differs from it only by being open, powered or
	 * ajar (someone opened a door, a locker, a box while walking the map), else the cell as it stands, shut.
	 */
	static BlockState asPlanned(BlockState standing, BlockState planned) {
		BlockState shut = shut(standing);
		return shut.equals(shut(planned)) ? planned : shut;
	}

	/** A door, a locker, a box shut, not powered, not ajar. */
	static BlockState shut(BlockState state) {
		BlockState out = state;

		if (out.hasProperty(BlockStateProperties.OPEN)) {
			out = out.setValue(BlockStateProperties.OPEN, false);
		}

		if (out.hasProperty(BlockStateProperties.POWERED)) {
			out = out.setValue(BlockStateProperties.POWERED, false);
		}

		if (out.getBlock() instanceof InstituteDoorBlock) {
			out = out.setValue(InstituteDoorBlock.AJAR, false);
		}

		return out;
	}

	// --- The overlay ---------------------------------------------------------------------------------------------

	/** What the person sees of the markup (world positions). */
	public MapMarkupPayload payload() {
		BlockPos origin = origin();
		List<MapMarkupPayload.Point> points = new ArrayList<>();
		this.markup.spawns().forEach(spawn -> points.add(new MapMarkupPayload.Point(MapMarkupPayload.SPAWN, "", origin.offset(spawn.pos()))));
		this.markup.searchPoints().forEach(point -> points.add(new MapMarkupPayload.Point(MapMarkupPayload.SEARCH, "", origin.offset(point))));

		for (Map.Entry<String, List<BlockPos>> group : this.markup.slots().entrySet()) {
			group.getValue().forEach(slot -> points.add(new MapMarkupPayload.Point(MapMarkupPayload.SLOT, group.getKey(), origin.offset(slot))));
		}

		for (List<BlockPos> line : this.markup.tripwires()) {
			line.forEach(cell -> points.add(new MapMarkupPayload.Point(MapMarkupPayload.TRIPWIRE, "", origin.offset(cell))));
		}

		RoomGraph rooms = this.template.rooms();

		for (RoomGraph.Portal portal : rooms.portals()) {
			Vec3 center = portal.center();
			points.add(new MapMarkupPayload.Point(MapMarkupPayload.PORTAL, portal.kind(),
					origin.offset(BlockPos.containing(center.x, center.y + 0.1, center.z))));
		}

		List<MapMarkupPayload.Route> routes = new ArrayList<>();
		this.markup.routes().forEach((name, route) -> routes.add(new MapMarkupPayload.Route(name, route.stream().map(origin::offset).toList())));
		List<MapMarkupPayload.Box> boxes = new ArrayList<>();

		for (MapZone zone : this.markup.zones().values()) {
			boolean room = zone.id().startsWith(MapTemplate.ROOM_PREFIX);
			boxes.add(new MapMarkupPayload.Box(room ? MapMarkupPayload.ROOM : MapMarkupPayload.ZONE,
					room ? zone.id().substring(MapTemplate.ROOM_PREFIX.length()) : zone.id(), origin.offset(zone.min()), origin.offset(zone.max())));
		}

		this.markup.forbidden().values().forEach(zone -> boxes.add(new MapMarkupPayload.Box(MapMarkupPayload.FORBIDDEN, zone.id(),
				origin.offset(zone.min()), origin.offset(zone.max()))));
		List<MapMarkupPayload.Problem> shown = this.problems.stream().map(problem -> new MapMarkupPayload.Problem(problem.key(), problem.name(),
				origin.offset(problem.pos()))).toList();
		return new MapMarkupPayload(true, this.template.id().toString(), this.tool.id(), this.toolName, points, routes, boxes, shown);
	}
}
