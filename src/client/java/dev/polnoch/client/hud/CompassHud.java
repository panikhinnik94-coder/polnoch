package dev.polnoch.client.hud;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;

import dev.polnoch.Polnoch;
import dev.polnoch.body.BodyState;
import dev.polnoch.client.ClientTrialState;
import dev.polnoch.client.body.ClientBody;
import dev.polnoch.client.ping.ClientPings;
import dev.polnoch.client.ui.Ui;
import dev.polnoch.client.ui.UiSettings;
import dev.polnoch.net.TrialHudPayload;
import dev.polnoch.ping.PingKind;

/**
 * The compass (stage 11): a strip at the top of the screen in a round, like the scale of a radio dial — where the
 * player looks (С, СВ, В… with a tick every fifteen degrees), the team's marks in their colours and the teammates (a
 * red cross for one who is down); what is outside the strip waits at its edge as an arrow. It shows directions only:
 * where an objective lies the round does not tell (finding it is the trial).
 */
public final class CompassHud {
	public static final Identifier ID = Polnoch.id("compass_hud");
	/** The strip shows this many degrees to each side of the view. */
	private static final float HALF_SPAN = 75.0F;
	private static final int HEIGHT = 14;
	private static final String[] POINTS = {"n", "ne", "e", "se", "s", "sw", "w", "nw"};

	private CompassHud() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, HudLayout.shown(CompassHud::extract));
	}

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		LocalPlayer player = minecraft.player;
		int width = HudLayout.compassWidth(graphics.guiWidth());
		HudLayout.setCenterTop(8);

		if (player == null || !ClientTrialState.inRound() || ResultsHud.results() != null || !VanillaHud.inPlay() && !player.isSpectator()) {
			return;
		}

		// The room the player is in, under the strip (the team panel shows the teammates' rooms, not one's own).
		int placeY = width > 0 ? 4 + HEIGHT + 12 : 6;
		String place = VanillaHud.inPlay() ? ClientTrialState.hud().team().stream().filter(TrialHudPayload.Mate::self).map(TrialHudPayload.Mate::place)
				.findFirst().orElse("") : "";

		if (!place.isEmpty()) {
			// v0.6.1: the name of the room («Г · Машинное отделение») may take the free middle between the panels of the
			// edges, not only the width of the strip — a name cut short under the compass tells where one is no more.
			int fit = Math.max(Math.max(width, 110), HudLayout.centerRoom(graphics.guiWidth(), placeY - 1, placeY + 9) - 6);
			Component room = Ui.fit(Component.translatable(place), fit);
			int roomWidth = Ui.width(room);
			int cx = graphics.guiWidth() / 2;
			graphics.fill(cx - roomWidth / 2 - 3, placeY - 1, cx + roomWidth / 2 + 3, placeY + 9, 0x90000000);
			Ui.centered(graphics, room, cx, placeY, Ui.DIM);
			HudLayout.setCenterTop(placeY + 12);
		} else {
			HudLayout.setCenterTop(width > 0 ? 4 + HEIGHT + 12 : 8);
		}

		if (width <= 0 || !UiSettings.compass()) {
			return;
		}

		float partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
		Entity camera = minecraft.getCameraEntity() == null ? player : minecraft.getCameraEntity();
		// Minecraft's yaw: 0 is south, 90 west; the compass reads 0 at north, clockwise.
		float heading = Mth.wrapDegrees(camera.getYRot() + 180.0F);
		int left = (graphics.guiWidth() - width) / 2;
		int top = 4;
		Ui.panel(graphics, left, top, width, HEIGHT);
		int middle = left + width / 2;
		graphics.enableScissor(left + 1, top + 1, left + width - 1, top + HEIGHT - 1);

		for (int degrees = 0; degrees < 360; degrees += 15) {
			float delta = Mth.wrapDegrees(degrees - heading);

			if (Math.abs(delta) > HALF_SPAN + 8) {
				continue;
			}

			int x = middle + Math.round(delta / HALF_SPAN * (width / 2.0F - 6));

			if (degrees % 45 == 0) {
				Component point = Component.translatable("hud.polnoch.compass." + POINTS[degrees / 45]);
				boolean cardinal = degrees % 90 == 0;
				Ui.centered(graphics, point, x, top + 3, cardinal ? (degrees == 0 ? Ui.RED : Ui.INK) : Ui.DIM);
			} else {
				graphics.fill(x, top + HEIGHT - 5, x + 1, top + HEIGHT - 2, Ui.FAINT);
			}
		}

		graphics.disableScissor();
		// The needle: where the player looks.
		graphics.fill(middle, top - 1, middle + 1, top + 2, Ui.AMBER);
		graphics.fill(middle, top + HEIGHT - 2, middle + 1, top + HEIGHT + 1, Ui.AMBER);
		Vec3 eye = camera.getEyePosition(partialTick);

		for (ClientPings.Mark mark : ClientPings.marks()) {
			marker(graphics, eye, mark.position(minecraft, partialTick), heading, left, top, width, "ping", PingHud.color(mark.kind()),
					mark.kind() == PingKind.ENEMY);
		}

		if (minecraft.level != null) {
			for (Player other : minecraft.level.players()) {
				if (other == player || other == camera || other.isSpectator()) {
					continue;
				}

				BodyState state = ClientBody.state(other).orElse(null);
				boolean downed = state != null && state.downed();
				marker(graphics, eye, other.getPosition(partialTick), heading, left, top, width, downed ? "cross" : "person",
						downed ? Ui.RED : Ui.CYAN, downed);
			}
		}
	}

	/** A mark on the strip, or an arrow at its edge when it is behind the strip's span. */
	private static void marker(GuiGraphicsExtractor graphics, Vec3 eye, Vec3 at, float heading, int left, int top, int width, String icon, int color,
			boolean urgent) {
		double dx = at.x - eye.x;
		double dz = at.z - eye.z;

		if (dx * dx + dz * dz < 0.25) {
			return;
		}

		// The direction to the point as the compass reads it: atan2 of east and north.
		float bearing = (float) Math.toDegrees(Math.atan2(dx, -dz));
		float delta = Mth.wrapDegrees(bearing - heading);
		int middle = left + width / 2;
		boolean blink = !urgent || Ui.blink(350);

		if (Math.abs(delta) <= HALF_SPAN) {
			int x = middle + Math.round(delta / HALF_SPAN * (width / 2.0F - 6));
			Ui.icon(graphics, icon, x - 4, top + HEIGHT + 1, blink ? color : Ui.withAlpha(color, 0.45F));
			return;
		}

		String arrow = delta < 0 ? "◀" : "▶";
		int x = delta < 0 ? left - 7 : left + width + 2;
		Ui.text(graphics, arrow, x, top + 3, blink ? color : Ui.withAlpha(color, 0.45F));
	}
}
