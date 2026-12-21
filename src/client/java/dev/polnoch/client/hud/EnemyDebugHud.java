package dev.polnoch.client.hud;

import java.util.ArrayList;
import java.util.List;

import org.joml.Matrix3x2fStack;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.client.ClientDebugState;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.enemy.ClientEnemies;
import dev.polnoch.client.stealth.ClientStealth;
import dev.polnoch.enemy.BehaviorNode;
import dev.polnoch.enemy.EnemyActivity;
import dev.polnoch.enemy.EnemyState;
import dev.polnoch.net.EnemyDebugPayload;

/**
 * The AI debug overlay (debug mode, stage 4): for every enemy of the round its cone of sight on the floor — the edges
 * to the full range at which it sees a player walking in full light, and a bright arc at the range at which it sees
 * <i>you</i> now (your visibility × that range); its path ahead as a dotted line; the place it heads for (the last known
 * place of its target) as a cross; over its head its name, state, awareness, the leaf of its behavior tree that runs
 * (stage 22) and its target. A panel at the bottom right
 * lists them all. The colour tells the state: green patrol, yellow alert, orange check and search, red chase, purple
 * lost target, blue hiding spot search.
 */
public final class EnemyDebugHud {
	public static final Identifier ID = Polnoch.id("enemy_debug_hud");

	private static final int BACKGROUND = 0xB0000000;
	private static final int TITLE = 0xFFFF9C8F;
	private static final int TEXT = 0xFFD8D8D8;
	private static final int MUTED = 0xFFA8B4BC;
	private static final int PATH = 0xFFE8E8E8;
	private static final float SCALE = 0.75F;
	/** Points of the cone edges and arcs are this far apart, blocks. */
	private static final double STEP = 0.35;

	private EnemyDebugHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, HudLayout.shown(EnemyDebugHud::extract));
	}

	/** The colour of a state. */
	public static int color(EnemyState state) {
		return switch (state) {
			case IDLE -> 0xFFA0A0A0;
			case PATROL -> 0xFF6BD66B;
			case ALERT -> 0xFFF2D14B;
			case INVESTIGATE, SEARCH -> 0xFFF29B3B;
			case CHASE -> 0xFFFF4A3D;
			case LOST -> 0xFFC77DFF;
			case HIDING_SEARCH -> 0xFF5FB3FF;
			case BREAKER -> 0xFF4FE0C8;
			case ROUND -> 0xFFE8E4FF;
			case LISTEN -> 0xFF8FA8FF;
			case FLEE -> 0xFFB0B0B0;
			case AMBUSH -> 0xFFFF2E8A;
			case STEAL -> 0xFF9F7FD6;
			case SCATTER -> 0xFF2F9FB0;
		};
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();

		if (!ClientDebugState.isEnabled() || !ClientTrialState.inRound() || minecraft.player == null || minecraft.level == null) {
			return;
		}

		ClientEnemies.debug().ifPresent(payload -> {
			float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
			double myShare = Math.clamp(ClientStealth.state(minecraft.player).visibility(), 0, 100) / 100.0;

			for (EnemyDebugPayload.EnemyLine line : payload.enemies()) {
				Entity entity = minecraft.level.getEntity(line.entity());

				if (entity == null) {
					continue;
				}

				Vec3 pos = entity.getPosition(partialTick);
				int color = color(EnemyState.byOrdinal(line.state()));
				cone(graphics, minecraft, pos, line, color, myShare);
				path(graphics, minecraft, line);
				line.heading().ifPresent(point -> cross(graphics, minecraft, point, color));
				label(graphics, minecraft, pos.add(0, entity.getBbHeight() + 0.9, 0), line, color);
			}

			panel(graphics, minecraft.font, payload);
		});
	}

	/** The first line of an enemy: «Санитар · погоня · 100 %». */
	static Component head(EnemyDebugPayload.EnemyLine line) {
		return Component.translatable("hud.polnoch.debug.enemy.line", Component.translatable(line.name()),
				Component.translatable(EnemyState.byOrdinal(line.state()).langKey()), line.awareness());
	}

	/** The second line: what it is busy with, the leaf of its behavior tree that runs and whom it hunts. */
	static Component detail(EnemyDebugPayload.EnemyLine line) {
		Component activity = Component.translatable(EnemyActivity.byOrdinal(line.activity()).langKey());
		Component doing = line.node() < 0 ? activity : Component.translatable("hud.polnoch.debug.enemy.node", activity,
				Component.translatable(BehaviorNode.Type.byOrdinal(line.node()).langKey()));
		return line.target().isEmpty() ? doing : Component.translatable("hud.polnoch.debug.enemy.target", doing, line.target());
	}

	private static void cone(GuiGraphicsExtractor graphics, Minecraft minecraft, Vec3 pos, EnemyDebugPayload.EnemyLine line, int color, double myShare) {
		Vec3 origin = pos.add(0, 0.05, 0);
		double half = line.fov() / 2.0;
		double full = line.sightRange();
		double mine = Math.max(0.5, full * myShare);
		int dim = 0x70000000 | color & 0xFFFFFF;

		for (double side : new double[] {-half, half}) {
			Vec3 edge = direction(line.headYaw() + side);
			segment(graphics, minecraft, origin, origin.add(edge.scale(full)), dim, 1);
			segment(graphics, minecraft, origin, origin.add(edge.scale(Math.min(mine, full))), color, 2);
		}

		int steps = Math.max(2, (int) Math.ceil(line.fov() / 8.0));

		for (int i = 0; i <= steps; i++) {
			double yaw = line.headYaw() - half + line.fov() * i / steps;
			Vec3 direction = direction(yaw);
			dot(graphics, minecraft, origin.add(direction.scale(full)), dim, 1);
			dot(graphics, minecraft, origin.add(direction.scale(Math.min(mine, full))), color, 2);
		}
	}

	private static void path(GuiGraphicsExtractor graphics, Minecraft minecraft, EnemyDebugPayload.EnemyLine line) {
		List<Vec3> points = line.path();

		for (int i = 0; i < points.size(); i++) {
			Vec3 point = points.get(i).add(0, 0.1, 0);
			dot(graphics, minecraft, point, PATH, 3);

			if (i + 1 < points.size()) {
				segment(graphics, minecraft, point, points.get(i + 1).add(0, 0.1, 0), PATH, 1);
			}
		}
	}

	private static void cross(GuiGraphicsExtractor graphics, Minecraft minecraft, Vec3 point, int color) {
		int[] spot = onScreen(minecraft, graphics, point.add(0, 0.1, 0));

		if (spot == null) {
			return;
		}

		for (int d = -4; d <= 4; d++) {
			graphics.fill(spot[0] + d, spot[1] + d, spot[0] + d + 2, spot[1] + d + 2, color);
			graphics.fill(spot[0] + d, spot[1] - d, spot[0] + d + 2, spot[1] - d + 2, color);
		}
	}

	private static void label(GuiGraphicsExtractor graphics, Minecraft minecraft, Vec3 above, EnemyDebugPayload.EnemyLine line, int color) {
		int[] spot = onScreen(minecraft, graphics, above);

		if (spot == null) {
			return;
		}

		Font font = minecraft.font;
		graphics.centeredText(font, head(line), spot[0], spot[1], color);
		graphics.centeredText(font, detail(line), spot[0], spot[1] + font.lineHeight + 1, TEXT);
	}

	/** The panel at the bottom right, in small print: two lines for every enemy. */
	private static void panel(GuiGraphicsExtractor graphics, Font font, EnemyDebugPayload payload) {
		List<Component> lines = new ArrayList<>();
		List<Integer> colors = new ArrayList<>();
		lines.add(Component.translatable("hud.polnoch.debug.enemy.title"));
		colors.add(TITLE);

		for (EnemyDebugPayload.EnemyLine line : payload.enemies()) {
			lines.add(head(line));
			colors.add(color(EnemyState.byOrdinal(line.state())));
			lines.add(detail(line));
			colors.add(MUTED);
		}

		int width = 0;

		for (Component line : lines) {
			width = Math.max(width, font.width(line));
		}

		width += 10;
		int height = (font.lineHeight + 1) * lines.size() + 6;
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(graphics.guiWidth() - 4 - width * SCALE, graphics.guiHeight() - 64 - height * SCALE);
		pose.scale(SCALE, SCALE);
		graphics.fill(0, 0, width, height, BACKGROUND);
		graphics.fill(width - 2, 0, width, height, TITLE);

		for (int i = 0; i < lines.size(); i++) {
			graphics.text(font, lines.get(i), 4, 4 + (font.lineHeight + 1) * i, colors.get(i), true);
		}

		pose.popMatrix();
	}

	/** A horizontal unit vector along a Minecraft yaw (0 south, 90 west). */
	private static Vec3 direction(double yaw) {
		double radians = Math.toRadians(yaw);
		return new Vec3(-Math.sin(radians), 0.0, Math.cos(radians));
	}

	/** A dotted line in the world. */
	private static void segment(GuiGraphicsExtractor graphics, Minecraft minecraft, Vec3 from, Vec3 to, int color, int size) {
		double length = from.distanceTo(to);
		int samples = Math.max(1, (int) Math.ceil(length / STEP));

		for (int i = 0; i <= samples; i++) {
			dot(graphics, minecraft, from.lerp(to, i / (double) samples), color, size);
		}
	}

	private static void dot(GuiGraphicsExtractor graphics, Minecraft minecraft, Vec3 world, int color, int size) {
		int[] spot = onScreen(minecraft, graphics, world);

		if (spot != null) {
			graphics.fill(spot[0], spot[1], spot[0] + size, spot[1] + size, color);
		}
	}

	/** Where a point of the world is on the screen, or null when it is behind the camera or off the screen. */
	private static int[] onScreen(Minecraft minecraft, GuiGraphicsExtractor graphics, Vec3 world) {
		Vec3 ndc = HudProjection.project(minecraft, world);

		if (ndc.z > 1.0 || Math.abs(ndc.x) > 1.0 || Math.abs(ndc.y) > 1.0) {
			return null;
		}

		int x = (int) Math.round((ndc.x + 1.0) / 2.0 * graphics.guiWidth());
		int y = (int) Math.round((1.0 - ndc.y) / 2.0 * graphics.guiHeight());
		return new int[] {x, y};
	}
}
