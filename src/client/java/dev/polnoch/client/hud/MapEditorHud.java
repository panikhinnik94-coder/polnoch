package dev.polnoch.client.hud;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.joml.Matrix3x2fStack;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientDebugState;
import dev.polnoch.client.editor.ClientMapEditor;
import dev.polnoch.net.MapMarkupPayload;

/**
 * The overlay of the map editor (stage 12): the markup of the map around the person — search points (magenta squares),
 * spawns («S»), objective slots (the first letter of the group, yellow), patrol routes (a colour each, dotted from point
 * to point, numbered), tripwire places (red), the portals of the room graph (cyan diamonds with their kind) and the names
 * of the rooms; what the validator found is a red cross with its message. Only the floor the person stands on is drawn
 * (the validator's problems everywhere); what a wall hides is drawn dim and without its label. A panel at the top left
 * (under the debug plate) names the map, the marker's tool and the counts.
 */
public final class MapEditorHud {
	public static final Identifier ID = Polnoch.id("map_editor_hud");

	private static final int BACKGROUND = 0xB0000000;
	private static final int TITLE = 0xFF8FD3FF;
	private static final int TEXT = 0xFFD8D8D8;
	private static final int MUTED = 0xFFA8B4BC;
	private static final int SEARCH = 0xFFE060E0;
	private static final int SPAWN = 0xFF60F060;
	private static final int SLOT = 0xFFFFD84A;
	private static final int TRIPWIRE = 0xFFFF5050;
	private static final int PORTAL = 0xFF5FE0E8;
	private static final int ROOM = 0xFFEFEFEF;
	private static final int FORBIDDEN = 0xFFFF7A7A;
	private static final int PROBLEM = 0xFFFF3030;
	private static final int[] ROUTES = {0xFFFF6B6B, 0xFF6BFF8B, 0xFFFFC85A, 0xFF7AA0FF, 0xFFFF7AE0, 0xFF7AFFF0, 0xFFC0FF7A, 0xFFFFA07A};
	/** What a wall hides keeps this much of its colour. */
	private static final int HIDDEN_ALPHA = 0x50;
	/** Markup farther from the eyes than this is not drawn. */
	private static final double RANGE = 36.0;
	/** Names of rooms and routes are written this near, the kind of a portal nearer. */
	private static final double LABEL_RANGE = 18.0;
	private static final double PORTAL_LABEL_RANGE = 9.0;
	/** The floor drawn: from this far under the feet to this far over them. */
	private static final double FLOOR_BELOW = 2.0;
	private static final double FLOOR_ABOVE = 3.5;
	private static final double STEP = 0.35;
	private static final float SCALE = 0.75F;
	/** The debug plate's height at the top left (see {@link DebugHud}). */
	private static final int DEBUG_PLATE = 30;

	private MapEditorHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, HudLayout.shown(MapEditorHud::extract));
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();

		if (!ClientMapEditor.editing() || minecraft.player == null || minecraft.level == null) {
			return;
		}

		MapMarkupPayload markup = ClientMapEditor.markup();
		String roomKey = "map." + markup.map().replace(':', '.') + ".room.";
		float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
		Vec3 eye = minecraft.player.getEyePosition(partialTick);
		View view = new View(minecraft, graphics, eye, eye.y - minecraft.player.getEyeHeight());
		Font font = minecraft.font;

		for (MapMarkupPayload.Box box : markup.boxes()) {
			Vec3 middle = new Vec3((box.min().getX() + box.max().getX() + 1) / 2.0, box.min().getY() + 1.2, (box.min().getZ() + box.max().getZ() + 1) / 2.0);

			if (middle.distanceTo(eye) > LABEL_RANGE || !view.onFloor(box.min().getY()) || !view.seen(middle)) {
				continue;
			}

			int[] spot = view.onScreen(middle);

			if (spot != null) {
				int color = box.kind() == MapMarkupPayload.ROOM ? ROOM : box.kind() == MapMarkupPayload.FORBIDDEN ? FORBIDDEN : MUTED;
				// A room by its name in the team panel (an imported map may have none yet), a zone by its id.
				Component label = box.kind() == MapMarkupPayload.ROOM ? Component.translatableWithFallback(roomKey + box.name(), box.name())
						: Component.literal(box.name());
				graphics.centeredText(font, label, spot[0], spot[1], color);
			}
		}

		int routeIndex = 0;

		for (MapMarkupPayload.Route route : markup.routes()) {
			int color = ROUTES[routeIndex++ % ROUTES.length];
			List<BlockPos> points = route.points();
			List<Vec3> at = points.stream().map(point -> Vec3.atBottomCenterOf(point).add(0, 0.15, 0)).toList();
			boolean[] seen = new boolean[at.size()];

			for (int i = 0; i < at.size(); i++) {
				seen[i] = at.get(i).distanceTo(eye) <= RANGE && view.seen(at.get(i));
			}

			for (int i = 0; i < at.size(); i++) {
				int next = (i + 1) % at.size();
				boolean near = view.onFloor(points.get(i).getY()) || view.onFloor(points.get(next).getY());

				if (near && (at.get(i).distanceTo(eye) <= RANGE || at.get(next).distanceTo(eye) <= RANGE)) {
					segment(graphics, view, at.get(i), at.get(next), seen[i] || seen[next] ? color : dim(color));
				}

				if (!view.onFloor(points.get(i).getY()) || at.get(i).distanceTo(eye) > RANGE) {
					continue;
				}

				int[] spot = view.onScreen(at.get(i));

				if (spot != null) {
					graphics.fill(spot[0] - 3, spot[1] - 3, spot[0] + 3, spot[1] + 3, seen[i] ? color : dim(color));

					if (seen[i] && at.get(i).distanceTo(eye) <= LABEL_RANGE) {
						graphics.centeredText(font, Component.literal(route.name() + " " + (i + 1)), spot[0], spot[1] - 12, color);
					}
				}
			}
		}

		for (MapMarkupPayload.Point point : markup.points()) {
			Vec3 at = Vec3.atBottomCenterOf(point.pos()).add(0, point.kind() == MapMarkupPayload.PORTAL ? 0.5 : 0.1, 0);

			if (at.distanceTo(eye) > RANGE || !view.onFloor(point.pos().getY())) {
				continue;
			}

			int[] spot = view.onScreen(at);

			if (spot == null) {
				continue;
			}

			boolean seen = view.seen(at);

			switch (point.kind()) {
				case MapMarkupPayload.SEARCH -> graphics.fill(spot[0] - 2, spot[1] - 2, spot[0] + 2, spot[1] + 2, seen ? SEARCH : dim(SEARCH));
				case MapMarkupPayload.SPAWN -> graphics.centeredText(font, Component.literal("S"), spot[0], spot[1] - 4, seen ? SPAWN : dim(SPAWN));
				case MapMarkupPayload.SLOT -> {
					graphics.fill(spot[0] - 2, spot[1] - 2, spot[0] + 2, spot[1] + 2, seen ? SLOT : dim(SLOT));

					if (seen) {
						graphics.centeredText(font, Component.literal(point.name().isEmpty() ? "?" : point.name().substring(0, 1).toUpperCase(Locale.ROOT)),
								spot[0], spot[1] - 12, SLOT);
					}
				}
				case MapMarkupPayload.TRIPWIRE -> graphics.fill(spot[0] - 3, spot[1] - 1, spot[0] + 3, spot[1] + 1, seen ? TRIPWIRE : dim(TRIPWIRE));
				case MapMarkupPayload.PORTAL -> {
					int color = seen ? PORTAL : dim(PORTAL);

					// A diamond: widening rows down to the middle, narrowing rows below it.
					for (int d = 0; d <= 3; d++) {
						graphics.fill(spot[0] - d, spot[1] - 3 + d, spot[0] + d + 1, spot[1] - 2 + d, color);
						graphics.fill(spot[0] - d, spot[1] + 3 - d, spot[0] + d + 1, spot[1] + 4 - d, color);
					}

					if (seen && at.distanceTo(eye) <= PORTAL_LABEL_RANGE) {
						graphics.centeredText(font, Component.translatable("hud.polnoch.editor.portal." + point.name()), spot[0], spot[1] + 6, PORTAL);
					}
				}
				default -> {
				}
			}
		}

		for (MapMarkupPayload.Problem problem : markup.problems()) {
			Vec3 at = Vec3.atCenterOf(problem.pos());

			if (at.distanceTo(eye) > RANGE) {
				continue;
			}

			int[] spot = view.onScreen(at);

			if (spot != null) {
				for (int d = -5; d <= 5; d++) {
					graphics.fill(spot[0] + d, spot[1] + d, spot[0] + d + 2, spot[1] + d + 2, PROBLEM);
					graphics.fill(spot[0] + d, spot[1] - d, spot[0] + d + 2, spot[1] - d + 2, PROBLEM);
				}

				graphics.centeredText(font, Component.translatable(problem.key(), problem.name()), spot[0], spot[1] + 8, PROBLEM);
			}
		}

		panel(graphics, font, markup);
	}

	/** The panel at the top left: the map, the tool, the counts, the problems, how the marker works. */
	private static void panel(GuiGraphicsExtractor graphics, Font font, MapMarkupPayload markup) {
		int searches = 0;
		int spawns = 0;
		int slots = 0;
		int portals = 0;

		for (MapMarkupPayload.Point point : markup.points()) {
			switch (point.kind()) {
				case MapMarkupPayload.SEARCH -> searches++;
				case MapMarkupPayload.SPAWN -> spawns++;
				case MapMarkupPayload.SLOT -> slots++;
				case MapMarkupPayload.PORTAL -> portals++;
				default -> {
				}
			}
		}

		long rooms = markup.boxes().stream().filter(box -> box.kind() == MapMarkupPayload.ROOM).count();
		List<Component> lines = new ArrayList<>();
		List<Integer> colors = new ArrayList<>();
		lines.add(Component.translatable("hud.polnoch.editor.title", markup.map()));
		colors.add(TITLE);
		lines.add(Component.translatable("hud.polnoch.editor.tool", Component.translatable("commands.polnoch.map.tool." + markup.tool()), markup.toolName()));
		colors.add(TEXT);
		lines.add(Component.translatable("hud.polnoch.editor.counts", spawns, searches, slots, markup.routes().size()));
		colors.add(MUTED);
		lines.add(Component.translatable("hud.polnoch.editor.graph", rooms, portals));
		colors.add(MUTED);

		if (!markup.problems().isEmpty()) {
			lines.add(Component.translatable("hud.polnoch.editor.problems", markup.problems().size()));
			colors.add(PROBLEM);
		}

		lines.add(Component.translatable("hud.polnoch.editor.hint"));
		colors.add(MUTED);
		int width = 0;

		for (Component line : lines) {
			width = Math.max(width, font.width(line));
		}

		width += 10;
		int height = (font.lineHeight + 1) * lines.size() + 6;
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(4, ClientDebugState.isEnabled() ? 4 + DEBUG_PLATE : 4);
		pose.scale(SCALE, SCALE);
		graphics.fill(0, 0, width, height, BACKGROUND);
		graphics.fill(0, 0, 2, height, TITLE);

		for (int i = 0; i < lines.size(); i++) {
			graphics.text(font, lines.get(i), 6, 4 + (font.lineHeight + 1) * i, colors.get(i), true);
		}

		pose.popMatrix();
	}

	/** A dotted line in the world. */
	private static void segment(GuiGraphicsExtractor graphics, View view, Vec3 from, Vec3 to, int color) {
		double length = from.distanceTo(to);
		int samples = Math.max(1, (int) Math.ceil(length / STEP));

		for (int i = 0; i <= samples; i++) {
			int[] spot = view.onScreen(from.lerp(to, i / (double) samples));

			if (spot != null) {
				graphics.fill(spot[0], spot[1], spot[0] + 2, spot[1] + 2, color);
			}
		}
	}

	/** A colour as what a wall hides: most of it see-through. */
	private static int dim(int color) {
		return HIDDEN_ALPHA << 24 | color & 0xFFFFFF;
	}

	/**
	 * Where the person looks from: the screen, the floor they stand on ({@code feet}: the height of their feet), what a
	 * wall hides.
	 */
	private record View(Minecraft minecraft, GuiGraphicsExtractor graphics, Vec3 eye, double feet) {
		/** Whether markup at the height {@code y} (a cell) is on the floor the person stands on. */
		boolean onFloor(int y) {
			return y >= this.feet - FLOOR_BELOW && y <= this.feet + FLOOR_ABOVE;
		}

		/** Whether nothing solid stands between the eyes and the point (a point inside a block counts as seen at its face). */
		boolean seen(Vec3 at) {
			BlockHitResult hit = this.minecraft.level.clip(new ClipContext(this.eye, at, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
					CollisionContext.empty()));
			return hit.getType() == HitResult.Type.MISS || hit.getLocation().distanceToSqr(at) < 0.36;
		}

		/** Where a point of the world is on the screen, or null when it is behind the camera or off the screen. */
		int[] onScreen(Vec3 world) {
			Vec3 ndc = HudProjection.project(this.minecraft, world);

			if (ndc.z > 1.0 || Math.abs(ndc.x) > 1.0 || Math.abs(ndc.y) > 1.0) {
				return null;
			}

			int x = (int) Math.round((ndc.x + 1.0) / 2.0 * this.graphics.guiWidth());
			int y = (int) Math.round((1.0 - ndc.y) / 2.0 * this.graphics.guiHeight());
			return new int[] {x, y};
		}
	}
}
