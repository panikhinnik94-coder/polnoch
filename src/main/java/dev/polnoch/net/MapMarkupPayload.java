package dev.polnoch.net;

import java.util.ArrayList;
import java.util.List;

import io.netty.buffer.ByteBuf;

import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import dev.polnoch.Polnoch;

/**
 * Server → client (stage 12): the markup of the map a person edits, for the editor's overlay — points (spawns, search
 * points, objective slots, tripwire cells, portals of the room graph), patrol routes, boxes (rooms, zones, forbidden
 * zones) and the problems the validator found last. World positions. Sent when the editing starts, after every change
 * and every validation; {@code active = false} hides the overlay.
 *
 * @param active   whether the person edits a map
 * @param map      the map's id
 * @param tool     what a click of the marker does ({@code point}, {@code spawn}, {@code slot}, {@code route}, {@code remove})
 * @param toolName the slot group or the route of the tool
 * @param points   the points
 * @param routes   the patrol routes
 * @param boxes    the boxes
 * @param problems the problems of the last validation
 */
public record MapMarkupPayload(boolean active, String map, String tool, String toolName, List<Point> points, List<Route> routes, List<Box> boxes,
		List<Problem> problems) implements CustomPacketPayload {
	public static final CustomPacketPayload.Type<MapMarkupPayload> TYPE = new CustomPacketPayload.Type<>(Polnoch.id("map_markup"));
	public static final StreamCodec<ByteBuf, MapMarkupPayload> STREAM_CODEC = StreamCodec.of(MapMarkupPayload::write, MapMarkupPayload::read);
	public static final MapMarkupPayload HIDDEN = new MapMarkupPayload(false, "", "", "", List.of(), List.of(), List.of(), List.of());
	private static final int MAX = 4096;

	/** Kinds of points. */
	public static final int SPAWN = 0;
	public static final int SEARCH = 1;
	public static final int SLOT = 2;
	public static final int TRIPWIRE = 3;
	public static final int PORTAL = 4;
	/** Kinds of boxes. */
	public static final int ROOM = 0;
	public static final int ZONE = 1;
	public static final int FORBIDDEN = 2;

	/** A point: its kind, its name (the slot group, the kind of a portal) and where it is. */
	public record Point(int kind, String name, BlockPos pos) {
	}

	public record Route(String name, List<BlockPos> points) {
	}

	/** A box: its kind, its name (a room without the prefix {@code room_}) and its corners, inclusive. */
	public record Box(int kind, String name, BlockPos min, BlockPos max) {
	}

	/** A problem: its lang key with the name of what it is about, and where. */
	public record Problem(String key, String name, BlockPos pos) {
	}

	private static void write(ByteBuf buf, MapMarkupPayload payload) {
		ByteBufCodecs.BOOL.encode(buf, payload.active);
		ByteBufCodecs.STRING_UTF8.encode(buf, payload.map);
		ByteBufCodecs.STRING_UTF8.encode(buf, payload.tool);
		ByteBufCodecs.STRING_UTF8.encode(buf, payload.toolName);
		int points = Math.min(payload.points.size(), MAX);
		ByteBufCodecs.VAR_INT.encode(buf, points);

		for (Point point : payload.points.subList(0, points)) {
			ByteBufCodecs.VAR_INT.encode(buf, point.kind());
			ByteBufCodecs.STRING_UTF8.encode(buf, point.name());
			writePos(buf, point.pos());
		}

		int routes = Math.min(payload.routes.size(), MAX);
		ByteBufCodecs.VAR_INT.encode(buf, routes);

		for (Route route : payload.routes.subList(0, routes)) {
			ByteBufCodecs.STRING_UTF8.encode(buf, route.name());
			int count = Math.min(route.points().size(), MAX);
			ByteBufCodecs.VAR_INT.encode(buf, count);

			for (BlockPos pos : route.points().subList(0, count)) {
				writePos(buf, pos);
			}
		}

		int boxes = Math.min(payload.boxes.size(), MAX);
		ByteBufCodecs.VAR_INT.encode(buf, boxes);

		for (Box box : payload.boxes.subList(0, boxes)) {
			ByteBufCodecs.VAR_INT.encode(buf, box.kind());
			ByteBufCodecs.STRING_UTF8.encode(buf, box.name());
			writePos(buf, box.min());
			writePos(buf, box.max());
		}

		int problems = Math.min(payload.problems.size(), MAX);
		ByteBufCodecs.VAR_INT.encode(buf, problems);

		for (Problem problem : payload.problems.subList(0, problems)) {
			ByteBufCodecs.STRING_UTF8.encode(buf, problem.key());
			ByteBufCodecs.STRING_UTF8.encode(buf, problem.name());
			writePos(buf, problem.pos());
		}
	}

	private static MapMarkupPayload read(ByteBuf buf) {
		boolean active = ByteBufCodecs.BOOL.decode(buf);
		String map = ByteBufCodecs.STRING_UTF8.decode(buf);
		String tool = ByteBufCodecs.STRING_UTF8.decode(buf);
		String toolName = ByteBufCodecs.STRING_UTF8.decode(buf);
		int count = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX);
		List<Point> points = new ArrayList<>(count);

		for (int i = 0; i < count; i++) {
			points.add(new Point(ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf), readPos(buf)));
		}

		count = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX);
		List<Route> routes = new ArrayList<>(count);

		for (int i = 0; i < count; i++) {
			String name = ByteBufCodecs.STRING_UTF8.decode(buf);
			int size = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX);
			List<BlockPos> route = new ArrayList<>(size);

			for (int j = 0; j < size; j++) {
				route.add(readPos(buf));
			}

			routes.add(new Route(name, List.copyOf(route)));
		}

		count = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX);
		List<Box> boxes = new ArrayList<>(count);

		for (int i = 0; i < count; i++) {
			boxes.add(new Box(ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf), readPos(buf),
					readPos(buf)));
		}

		count = Math.min(ByteBufCodecs.VAR_INT.decode(buf), MAX);
		List<Problem> problems = new ArrayList<>(count);

		for (int i = 0; i < count; i++) {
			problems.add(new Problem(ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf), readPos(buf)));
		}

		return new MapMarkupPayload(active, map, tool, toolName, List.copyOf(points), List.copyOf(routes), List.copyOf(boxes), List.copyOf(problems));
	}

	private static void writePos(ByteBuf buf, BlockPos pos) {
		ByteBufCodecs.VAR_INT.encode(buf, pos.getX());
		ByteBufCodecs.VAR_INT.encode(buf, pos.getY());
		ByteBufCodecs.VAR_INT.encode(buf, pos.getZ());
	}

	private static BlockPos readPos(ByteBuf buf) {
		return new BlockPos(ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf), ByteBufCodecs.VAR_INT.decode(buf));
	}

	@Override
	public Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
