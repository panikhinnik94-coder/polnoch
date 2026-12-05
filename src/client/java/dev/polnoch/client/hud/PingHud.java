package dev.polnoch.client.hud;

import org.joml.Matrix3x2fStack;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.body.BodyState;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.body.ClientBody;
import dev.polnoch.client.ping.ClientPings;
import dev.polnoch.ping.PingKind;

/**
 * Markers in the world, drawn over the screen: the team's marks (a diamond in the colour of the kind, with the
 * distance and who put it) and unconscious teammates (a red cross with the time left). A marker behind the player
 * or off the screen sticks to the edge on its side.
 */
public final class PingHud {
	public static final Identifier ID = Polnoch.id("ping_hud");

	private static final int MARGIN = 14;
	private static final int OUTLINE = 0xE0101010;
	private static final int TEXT = 0xFFE6E6E6;
	private static final int DOWNED = 0xFFFF4A3D;
	private static final int REVIVING = 0xFF7FD67F;

	private PingHud() {
	}

	public static void register() {
		HudElementRegistry.addFirst(ID, PingHud::extract);
	}

	/** Colour of a mark kind. */
	public static int color(PingKind kind) {
		return switch (kind) {
			case POINT -> 0xFFF2C94C;
			case ENEMY -> 0xFFFF4A3D;
			case ITEM -> 0xFF5ED1E8;
		};
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();

		if (minecraft.player == null || minecraft.level == null || !ClientTrialState.inRound()) {
			return;
		}

		float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
		Vec3 eye = minecraft.player.getEyePosition(partialTick);
		Font font = minecraft.font;

		for (Player other : minecraft.level.players()) {
			if (other == minecraft.player) {
				continue;
			}

			BodyState state = ClientBody.state(other).orElse(null);

			if (state == null || !state.downed()) {
				continue;
			}

			Vec3 at = other.getPosition(partialTick).add(0, other.getBbHeight() + 0.6, 0);
			Spot spot = spot(minecraft, graphics, at);
			cross(graphics, spot.x(), spot.y());
			long seconds = state.downedSecondsLeft(minecraft.level.getGameTime());
			Component line = state.revive() > 0
					? Component.translatable("hud.polnoch.downed_marker.reviving", other.getName())
					: Component.translatable("hud.polnoch.downed_marker", other.getName(), String.format("%d:%02d", seconds / 60, seconds % 60));
			graphics.centeredText(font, line, spot.x(), spot.y() + 7, state.revive() > 0 ? REVIVING : DOWNED);
		}

		for (ClientPings.Mark mark : ClientPings.marks()) {
			Vec3 at = mark.position(minecraft, partialTick);
			Spot spot = spot(minecraft, graphics, at);
			int color = color(mark.kind());
			diamond(graphics, spot.x(), spot.y(), color);
			int distance = (int) Math.round(eye.distanceTo(at));
			Component line = Component.translatable("hud.polnoch.ping.label", Component.translatable(mark.kind().langKey()), distance);
			graphics.centeredText(font, line, spot.x(), spot.y() + 7, color);

			if (spot.onScreen()) {
				graphics.centeredText(font, Component.literal(mark.owner()), spot.x(), spot.y() + 8 + font.lineHeight, TEXT);
			}
		}
	}

	/**
	 * Where a point of the world is on the screen. The game's projection gives the point in [-1, 1] on both axes
	 * (and {@code z > 1} for a point behind the camera); points off the screen are pulled to its edge.
	 */
	private static Spot spot(Minecraft minecraft, GuiGraphicsExtractor graphics, Vec3 world) {
		Vec3 ndc = minecraft.gameRenderer.projectPointToScreen(world);
		double x = ndc.x;
		double y = ndc.y;
		boolean behind = ndc.z > 1.0;

		if (behind) {
			x = -x;
			y = -y;
		}

		boolean onScreen = !behind && Math.abs(x) <= 1.0 && Math.abs(y) <= 1.0;

		if (!onScreen) {
			double scale = Math.max(Math.abs(x), Math.abs(y));

			if (scale < 1e-6) {
				// Straight behind: show it at the bottom.
				x = 0;
				y = -1;
			} else {
				x /= scale;
				y /= scale;
			}
		}

		int width = graphics.guiWidth();
		int height = graphics.guiHeight();
		int sx = (int) Math.round((x + 1.0) / 2.0 * width);
		int sy = (int) Math.round((1.0 - y) / 2.0 * height);
		return new Spot(Math.clamp(sx, MARGIN, width - MARGIN), Math.clamp(sy, MARGIN, height - MARGIN * 2), onScreen);
	}

	private static void diamond(GuiGraphicsExtractor graphics, int x, int y, int color) {
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate(x, y);
		pose.rotate((float) Math.toRadians(45));
		graphics.fill(-5, -5, 5, 5, OUTLINE);
		graphics.fill(-4, -4, 4, 4, color);
		graphics.fill(-2, -2, 2, 2, OUTLINE);
		pose.popMatrix();
	}

	private static void cross(GuiGraphicsExtractor graphics, int x, int y) {
		graphics.fill(x - 6, y - 2, x + 6, y + 2, OUTLINE);
		graphics.fill(x - 2, y - 6, x + 2, y + 6, OUTLINE);
		graphics.fill(x - 5, y - 1, x + 5, y + 1, DOWNED);
		graphics.fill(x - 1, y - 5, x + 1, y + 5, DOWNED);
	}

	private record Spot(int x, int y, boolean onScreen) {
	}
}
