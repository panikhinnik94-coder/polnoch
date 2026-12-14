package dev.polnoch.client.hud;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.body.BodyState;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.body.ClientBody;
import dev.polnoch.client.fx.Clouding;
import dev.polnoch.client.ping.ClientPings;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.ping.PingKind;

/**
 * Markers in the world, drawn over the screen: the team's marks (a diamond in the colour of the kind, with the
 * distance and who put it), unconscious teammates (a red cross with the time left) and the names of consumables lying
 * on the floor near the player. A marker behind the player or off the screen sticks to the edge on its side.
 */
public final class PingHud {
	public static final Identifier ID = Polnoch.id("ping_hud");

	private static final int MARGIN = 14;
	private static final int DOWNED = Ui.RED;
	private static final int REVIVING = Ui.GREEN;

	/** Items on the floor are named from this far, blocks. */
	private static final double ITEM_LABEL_RANGE = 6.0;
	private static final int ITEM_LABEL_BACK = 0xB0050907;
	private static List<String> itemLabels = List.of();

	private PingHud() {
	}

	/** The names drawn over items on the floor in the last frame (the client test reads them). */
	public static List<String> itemLabels() {
		return itemLabels;
	}

	public static void register() {
		HudElementRegistry.addFirst(ID, HudLayout.shown(PingHud::extract));
	}

	/** Colour of a mark kind. */
	public static int color(PingKind kind) {
		return switch (kind) {
			case POINT -> Ui.AMBER;
			case ENEMY -> Ui.RED;
			case ITEM -> Ui.CYAN;
		};
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();

		if (minecraft.player == null || minecraft.level == null || !ClientTrialState.inRound()) {
			return;
		}

		float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
		Vec3 eye = minecraft.player.getEyePosition(partialTick);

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
			Ui.icon(graphics, "cross", spot.x() - 4, spot.y() - 4, state.revive() > 0 ? REVIVING : Ui.blink(400) ? DOWNED : Ui.RED_DIM);
			long seconds = state.downedSecondsLeft(minecraft.level.getGameTime());
			Component line = state.revive() > 0
					? Component.translatable("hud.polnoch.downed_marker.reviving", other.getName())
					: Component.translatable("hud.polnoch.downed_marker", other.getName(), String.format("%d:%02d", seconds / 60, seconds % 60));
			label(graphics, line, spot.x(), spot.y() + 7, state.revive() > 0 ? REVIVING : DOWNED);
		}

		// Consumables lying about are named (the first playtest of v0.1.0): what was thrown away, what did not fit the
		// pockets by an open box, a cracked brick at an orderly's feet. Only near and in plain sight.
		List<String> named = new ArrayList<>();

		for (ItemEntity item : minecraft.level.getEntitiesOfClass(ItemEntity.class, minecraft.player.getBoundingBox().inflate(ITEM_LABEL_RANGE),
				entity -> entity.isAlive())) {
			Vec3 at = item.getPosition(partialTick).add(0, 0.55, 0);

			if (eye.distanceTo(at) > ITEM_LABEL_RANGE || minecraft.level.clip(new ClipContext(eye, at, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
					CollisionContext.empty())).getType() != HitResult.Type.MISS) {
				continue;
			}

			Spot spot = spot(minecraft, graphics, at);

			if (!spot.onScreen()) {
				continue;
			}

			ItemStack stack = item.getItem();
			Component line = stack.getCount() > 1 ? Component.translatable("message.polnoch.loot.item", stack.getHoverName(), stack.getCount())
					: stack.getHoverName();
			label(graphics, line, spot.x(), spot.y(), Ui.INK);
			named.add(line.getString());
		}

		itemLabels = List.copyOf(named);

		for (ClientPings.Mark mark : ClientPings.marks()) {
			Vec3 at = mark.position(minecraft, partialTick);
			Spot spot = spot(minecraft, graphics, at);
			int color = color(mark.kind());
			Ui.icon(graphics, "ping", spot.x() - 4, spot.y() - 4, color);
			int distance = (int) Math.round(eye.distanceTo(at));
			Component line = Component.translatable("hud.polnoch.ping.label", Component.translatable(mark.kind().langKey()), distance);
			label(graphics, line, spot.x(), spot.y() + 7, color);

			if (spot.onScreen()) {
				Ui.centered(graphics, Component.literal(mark.owner()), spot.x(), spot.y() + 18, Ui.DIM);
			}
		}
	}

	/**
	 * Where a point of the world is on the screen. The game's projection gives the point in [-1, 1] on both axes
	 * (and {@code z > 1} for a point behind the camera); points off the screen are pulled to its edge.
	 */
	private static Spot spot(Minecraft minecraft, GuiGraphicsExtractor graphics, Vec3 world) {
		Vec3 ndc = HudProjection.project(minecraft, world);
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
		// Stage 9: clouded, the marks drift off where they are, each its own way.
		float[] drift = Clouding.drift((float) (world.x * 0.37 + world.y * 0.11 + world.z * 0.53), System.nanoTime() / 5.0e7F % 100000.0F);
		int sx = (int) Math.round((x + 1.0) / 2.0 * width + drift[0]);
		int sy = (int) Math.round((1.0 - y) / 2.0 * height + drift[1]);
		return new Spot(Math.clamp(sx, MARGIN, width - MARGIN), Math.clamp(sy, MARGIN, height - MARGIN * 2), onScreen);
	}

	/** A line of text over the world on a strip of dark glass. */
	private static void label(GuiGraphicsExtractor graphics, Component line, int x, int y, int color) {
		int half = Ui.width(line) / 2 + 3;
		graphics.fill(x - half, y - 2, x + half, y + 9, ITEM_LABEL_BACK);
		Ui.centered(graphics, line, x, y, color);
	}

	private record Spot(int x, int y, boolean onScreen) {
	}
}
