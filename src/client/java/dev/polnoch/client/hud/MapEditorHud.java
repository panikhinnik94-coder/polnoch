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
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.editor.ClientMapEditor;
import dev.polnoch.net.MapMarkupPayload;

/**
 * The overlay of the map editor (stage 12): the markup of the map in the world around the camera — search points
 * (magenta squares), spawns («S»), objective slots (the first letter of the group, yellow), patrol routes (a colour each,
 * dotted from point to point, numbered), tripwire places (red), the portals of the room graph (cyan diamonds with their
 * kind) and the names of the rooms; what the validator found is a red cross with its message. A panel at the top right
 * names the map, the marker's tool and the counts.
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
	/** Markup farther from the camera than this is not drawn. */
	private static final double RANGE = 36.0;
	private static final double LABEL_RANGE = 22.0;
	private static final double STEP = 0.35;
	private static final float SCALE = 0.75F;

	private MapEditorHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, MapEditorHud::extract);
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();

		if (!ClientMapEditor.editing() || minecraft.player == null || minecraft.level == null) {
			return;
		}

		MapMarkupPayload markup = ClientMapEditor.markup();
		String roomKey = "map." + markup.map().replace(':', '.') + ".room.";
		Vec3 camera = minecraft.player.getEyePosition(deltaTracker.getGameTimeDeltaPartialTick(false));
		Font font = minecraft.font;

		for (MapMarkupPayload.Box box : markup.boxes()) {
			Vec3 floor = new Vec3((box.min().getX() + box.max().getX() + 1) / 2.0, box.min().getY() + 0.3, (box.min().getZ() + box.max().getZ() + 1) / 2.0);

			if (floor.distanceTo(camera) > LABEL_RANGE) {
				continue;
			}

			int[] spot = onScreen(minecraft, graphics, floor);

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

			for (int i = 0; i < points.size(); i++) {
				Vec3 from = Vec3.atBottomCenterOf(points.get(i)).add(0, 0.15, 0);
				Vec3 to = Vec3.atBottomCenterOf(points.get((i + 1) % points.size())).add(0, 0.15, 0);

				if (from.distanceTo(camera) <= RANGE || to.distanceTo(camera) <= RANGE) {
					segment(graphics, minecraft, from, to, color);
				}

				if (from.distanceTo(camera) <= RANGE) {
					int[] spot = onScreen(minecraft, graphics, from);

					if (spot != null) {
						graphics.fill(spot[0] - 3, spot[1] - 3, spot[0] + 3, spot[1] + 3, color);
						graphics.centeredText(font, Component.literal(route.name() + " " + (i + 1)), spot[0], spot[1] - 12, color);
					}
				}
			}
		}

		for (MapMarkupPayload.Point point : markup.points()) {
			Vec3 at = Vec3.atBottomCenterOf(point.pos()).add(0, 0.1, 0);

			if (at.distanceTo(camera) > RANGE) {
				continue;
			}

			int[] spot = onScreen(minecraft, graphics, at);

			if (spot == null) {
				continue;
			}

			switch (point.kind()) {
				case MapMarkupPayload.SEARCH -> graphics.fill(spot[0] - 2, spot[1] - 2, spot[0] + 2, spot[1] + 2, SEARCH);
				case MapMarkupPayload.SPAWN -> graphics.centeredText(font, Component.literal("S"), spot[0], spot[1] - 4, SPAWN);
				case MapMarkupPayload.SLOT -> {
					graphics.fill(spot[0] - 2, spot[1] - 2, spot[0] + 2, spot[1] + 2, SLOT);
					graphics.centeredText(font, Component.literal(point.name().isEmpty() ? "?" : point.name().substring(0, 1).toUpperCase(Locale.ROOT)),
							spot[0], spot[1] - 12, SLOT);
				}
				case MapMarkupPayload.TRIPWIRE -> graphics.fill(spot[0] - 3, spot[1] - 1, spot[0] + 3, spot[1] + 1, TRIPWIRE);
				case MapMarkupPayload.PORTAL -> {
					for (int d = 0; d <= 3; d++) {
						graphics.fill(spot[0] - 3 + d, spot[1] - d, spot[0] + 4 - d, spot[1] + d + 1, PORTAL);
					}

					if (at.distanceTo(camera) <= LABEL_RANGE) {
						graphics.centeredText(font, Component.translatable("hud.polnoch.editor.portal." + point.name()), spot[0], spot[1] + 6, PORTAL);
					}
				}
				default -> {
				}
			}
		}

		for (MapMarkupPayload.Problem problem : markup.problems()) {
			Vec3 at = Vec3.atBottomCenterOf(problem.pos()).add(0, 0.5, 0);

			if (at.distanceTo(camera) > RANGE) {
				continue;
			}

			int[] spot = onScreen(minecraft, graphics, at);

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

	/** The panel at the top right: the map, the tool, the counts, the problems, how the marker works. */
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
		pose.translate(graphics.guiWidth() - 4 - width * SCALE, 4);
		pose.scale(SCALE, SCALE);
		graphics.fill(0, 0, width, height, BACKGROUND);
		graphics.fill(width - 2, 0, width, height, TITLE);

		for (int i = 0; i < lines.size(); i++) {
			graphics.text(font, lines.get(i), 4, 4 + (font.lineHeight + 1) * i, colors.get(i), true);
		}

		pose.popMatrix();
	}

	/** A dotted line in the world. */
	private static void segment(GuiGraphicsExtractor graphics, Minecraft minecraft, Vec3 from, Vec3 to, int color) {
		double length = from.distanceTo(to);
		int samples = Math.max(1, (int) Math.ceil(length / STEP));

		for (int i = 0; i <= samples; i++) {
			int[] spot = onScreen(minecraft, graphics, from.lerp(to, i / (double) samples));

			if (spot != null) {
				graphics.fill(spot[0], spot[1], spot[0] + 2, spot[1] + 2, color);
			}
		}
	}

	/** Where a point of the world is on the screen, or null when it is behind the camera or off the screen. */
	private static int[] onScreen(Minecraft minecraft, GuiGraphicsExtractor graphics, Vec3 world) {
		Vec3 ndc = minecraft.gameRenderer.projectPointToScreen(world);

		if (ndc.z > 1.0 || Math.abs(ndc.x) > 1.0 || Math.abs(ndc.y) > 1.0) {
			return null;
		}

		int x = (int) Math.round((ndc.x + 1.0) / 2.0 * graphics.guiWidth());
		int y = (int) Math.round((1.0 - ndc.y) / 2.0 * graphics.guiHeight());
		return new int[] {x, y};
	}
}
